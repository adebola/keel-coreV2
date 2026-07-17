package io.factorialsystems.keel.tenant.internal;

import io.factorialsystems.keel.events.EventEnvelope;
import io.factorialsystems.keel.events.EventPublisher;
import io.factorialsystems.keel.tenant.TenantState;
import io.factorialsystems.keel.tenant.command.CreateTenant;
import io.factorialsystems.keel.tenant.event.TenantCreated;
import io.factorialsystems.keel.tenant.exceptions.TenantProvisioningException;
import io.factorialsystems.keel.tenant.internal.persistence.ProvisioningJobMapper;
import io.factorialsystems.keel.tenant.internal.persistence.TenantMapper;
import io.factorialsystems.keel.tenant.internal.persistence.TenantRow;
import io.factorialsystems.keel.tenant.spi.RealmProvisioner;
import io.factorialsystems.keel.tenant.spi.SchemaMigrator;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * The provisioning saga: registry write -> schema migrate -> realm create -> activate. Each step is
 * recorded in {@code provisioning_job}. The DB-mutating steps run in their own transactions;
 * ACTIVATE writes the registry row and the {@code tenant.created} outbox row in ONE transaction (no
 * dual-write, ADR-0001).
 *
 * <p>The saga is <b>idempotent / resumable</b>: the registry write is insert-if-absent, schema
 * migrate (Flyway history) and realm create (reconcile) are no-ops on a second run, and the caller
 * fixes the tenant id (idempotency reservation), so re-invoking {@link #provision(UUID,
 * CreateTenant)} after a partial failure <i>finishes</i> the provision rather than creating a
 * duplicate.
 *
 * <p>On failure every side effect is reversed (delete realm, drop schema — both idempotent), the
 * outcome of each reversal is recorded in {@code provisioning_job}, and the tenant is marked {@link
 * TenantState#FAILED}, so a failed provision leaves no live partial state and is queryable.
 */
@Component
class TenantProvisioner {

  private static final Logger log = LoggerFactory.getLogger(TenantProvisioner.class);

  enum Step {
    REGISTRY_WRITE,
    SCHEMA_MIGRATE,
    REALM_CREATE,
    ACTIVATE
  }

  enum JobStatus {
    RUNNING,
    COMPLETED,
    FAILED,
    COMPENSATED,
    COMPENSATION_FAILED
  }

  private final TenantMapper tenants;
  private final ProvisioningJobMapper jobs;
  private final EventPublisher events;
  private final SchemaMigrator schemaMigrator;
  private final RealmProvisioner realmProvisioner;
  private final ObjectMapper json;
  private final TransactionTemplate tx;

  TenantProvisioner(
      TenantMapper tenants,
      ProvisioningJobMapper jobs,
      EventPublisher events,
      SchemaMigrator schemaMigrator,
      RealmProvisioner realmProvisioner,
      ObjectMapper json,
      PlatformTransactionManager txManager) {
    this.tenants = tenants;
    this.jobs = jobs;
    this.events = events;
    this.schemaMigrator = schemaMigrator;
    this.realmProvisioner = realmProvisioner;
    this.json = json;
    this.tx = new TransactionTemplate(txManager);
  }

  /** Provision a brand-new tenant with a freshly allocated id. */
  UUID provision(CreateTenant command) {
    return provision(UUID.randomUUID(), command);
  }

  /**
   * Provision (or resume) the tenant with the given id. Safe to re-invoke after a partial failure:
   * each step is idempotent, so a retry finishes the provision rather than duplicating it.
   */
  UUID provision(UUID tenantId, CreateTenant command) {
    String schemaName = schemaNameFor(tenantId);

    // Already fully provisioned (idempotent replay of a success): nothing to do, and re-running
    // ACTIVATE would publish a duplicate tenant.created event.
    TenantRow existing = tenants.findById(tenantId);
    if (existing != null && existing.state() == TenantState.ACTIVE) {
      return tenantId;
    }

    try {
      // 1. REGISTRY_WRITE - insert the PROVISIONING row if absent (own tx, idempotent on retry).
      tx.executeWithoutResult(
          s -> {
            if (tenants.insertIfAbsent(
                    tenantId, command.name(), schemaName, TenantState.PROVISIONING)
                > 0) {
              recordStep(tenantId, Step.REGISTRY_WRITE, JobStatus.COMPLETED, null);
            }
          });

      // 2. SCHEMA_MIGRATE - create + migrate the tenant schema (DDL, out of band; Flyway =
      // idempotent).
      schemaMigrator.migrate(schemaName);
      tx.executeWithoutResult(
          s -> recordStep(tenantId, Step.SCHEMA_MIGRATE, JobStatus.COMPLETED, null));

      // 3. REALM_CREATE - per-tenant Keycloak realm (reconciles if it exists); returns the issuer
      // URI.
      String issuerUri = realmProvisioner.createRealm(tenantId.toString(), command.name());
      tx.executeWithoutResult(
          s -> recordStep(tenantId, Step.REALM_CREATE, JobStatus.COMPLETED, null));

      // 4. ACTIVATE - registry update + tenant.created outbox row in ONE tx.
      tx.executeWithoutResult(
          s -> {
            tenants.setIssuerAndState(tenantId, issuerUri, TenantState.ACTIVE);
            events.publish(tenantCreated(tenantId, command.name(), schemaName));
            recordStep(tenantId, Step.ACTIVATE, JobStatus.COMPLETED, null);
          });

      return tenantId;
    } catch (RuntimeException failure) {
      compensate(tenantId, schemaName, failure);
      throw new TenantProvisioningException(tenantId, failure);
    }
  }

  /**
   * Reverse every side effect (both reversals are idempotent no-ops if the side effect was never
   * created), record each reversal's outcome in {@code provisioning_job}, and mark the tenant
   * FAILED.
   */
  private void compensate(UUID tenantId, String schemaName, RuntimeException failure) {
    log.error("provisioning failed for {} - compensating: {}", tenantId, failure.getMessage());

    reverse(
        tenantId,
        Step.REALM_CREATE,
        () -> realmProvisioner.deleteRealm(tenantId.toString()),
        "delete realm");
    reverse(tenantId, Step.SCHEMA_MIGRATE, () -> schemaMigrator.drop(schemaName), "drop schema");

    safely(
        () ->
            tx.executeWithoutResult(
                s -> {
                  tenants.updateState(tenantId, TenantState.FAILED);
                  recordStep(tenantId, Step.ACTIVATE, JobStatus.FAILED, errorDetail(failure));
                }),
        "mark FAILED",
        tenantId);
  }

  /**
   * Run one idempotent reversal and record COMPENSATED / COMPENSATION_FAILED, so orphans are
   * queryable.
   */
  private void reverse(UUID tenantId, Step step, Runnable undo, String what) {
    JobStatus status;
    String detail = null;
    try {
      undo.run();
      status = JobStatus.COMPENSATED;
    } catch (RuntimeException e) {
      log.error("compensation '{}' failed for {}: {}", what, tenantId, e.getMessage());
      status = JobStatus.COMPENSATION_FAILED;
      detail = errorDetail(e);
    }
    final JobStatus recorded = status;
    final String recordedDetail = detail;
    safely(
        () -> tx.executeWithoutResult(s -> recordStep(tenantId, step, recorded, recordedDetail)),
        "record " + what,
        tenantId);
  }

  private void safely(Runnable action, String what, UUID tenantId) {
    try {
      action.run();
    } catch (RuntimeException e) {
      log.error("compensation step '{}' failed for {}: {}", what, tenantId, e.getMessage());
    }
  }

  private void recordStep(UUID tenantId, Step step, JobStatus status, String detail) {
    jobs.insert(UUID.randomUUID(), tenantId, step.name(), status.name(), detail);
  }

  private String errorDetail(RuntimeException failure) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("error", String.valueOf(failure.getMessage()));
    detail.put("type", failure.getClass().getSimpleName());

    try {
      return json.writeValueAsString(detail);
    } catch (Exception e) {
      return null;
    }
  }

  private EventEnvelope<TenantCreated> tenantCreated(
      UUID tenantId, String name, String schemaName) {
    return new EventEnvelope<>(
        UUID.randomUUID(),
        tenantId.toString(),
        TenantCreated.TYPE,
        TenantCreated.VERSION,
        Instant.now(),
        null,
        null,
        1L,
        new TenantCreated(tenantId, name, schemaName));
  }

  /** A schema-safe, unique name: {@code tenant_} + 12 hex chars (matches [A-Za-z0-9_]+). */
  private static String schemaNameFor(UUID tenantId) {
    return "tenant_" + tenantId.toString().replace("-", "").substring(0, 12);
  }
}
