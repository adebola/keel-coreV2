package io.factorialsystems.keel.tenant.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.factorialsystems.keel.events.EventEnvelope;
import io.factorialsystems.keel.events.EventPublisher;
import io.factorialsystems.keel.tenant.exceptions.TenantProvisioningException;
import io.factorialsystems.keel.tenant.TenantState;
import io.factorialsystems.keel.tenant.command.CreateTenant;
import io.factorialsystems.keel.tenant.event.TenantCreated;
import io.factorialsystems.keel.tenant.internal.persistence.ProvisioningJobMapper;
import io.factorialsystems.keel.tenant.internal.persistence.TenantMapper;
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

/**
 * The provisioning saga: registry write -> schema migrate -> realm create -> activate. Each step is
 * recorded in {@code provisioning_job}. The DB-mutating steps run in their own transactions;
 * ACTIVATE writes the registry row and the {@code tenant.created} outbox row in ONE transaction (no
 * dual-write, ADR-0001). On any failure the completed side effects are compensated in reverse
 * (delete realm, drop schema) and the tenant is marked CLOSED, so a failed provision leaves no live
 * partial state.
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
    COMPENSATED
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

  UUID provision(CreateTenant command) {
    UUID tenantId = UUID.randomUUID();
    String schemaName = schemaNameFor(tenantId);
    boolean schemaCreated = false;
    boolean realmCreated = false;

    try {
      // 1. REGISTRY_WRITE - insert the PROVISIONING registry row (own tx).
      tx.executeWithoutResult(
          s -> {
            tenants.insert(tenantId, command.name(), schemaName, TenantState.PROVISIONING);
            recordStep(tenantId, Step.REGISTRY_WRITE, JobStatus.COMPLETED, null);
          });

      // 2. SCHEMA_MIGRATE - create + migrate the tenant schema (DDL, out of band).
      schemaMigrator.migrate(schemaName);
      schemaCreated = true;
      tx.executeWithoutResult(
          s -> recordStep(tenantId, Step.SCHEMA_MIGRATE, JobStatus.COMPLETED, null));

      // 3. REALM_CREATE - per-tenant Keycloak realm; returns the issuer URI.
      String issuerUri = realmProvisioner.createRealm(tenantId.toString());
      realmCreated = true;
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
      compensate(tenantId, schemaName, schemaCreated, realmCreated, failure);
      throw new TenantProvisioningException(tenantId, failure);
    }
  }

  /** Reverse the completed side effects and leave the tenant CLOSED, with the error recorded. */
  private void compensate(
      UUID tenantId,
      String schemaName,
      boolean schemaCreated,
      boolean realmCreated,
      RuntimeException failure) {
    log.error("provisioning failed for {} - compensating: {}", tenantId, failure.getMessage());
    if (realmCreated) {
      safely(() -> realmProvisioner.deleteRealm(tenantId.toString()), "delete realm", tenantId);
    }
    if (schemaCreated) {
      safely(() -> schemaMigrator.drop(schemaName), "drop schema", tenantId);
    }
    safely(
        () ->
            tx.executeWithoutResult(
                s -> {
                  tenants.updateState(tenantId, TenantState.CLOSED);
                  recordStep(tenantId, Step.ACTIVATE, JobStatus.FAILED, errorDetail(failure));
                }),
        "mark CLOSED",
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
