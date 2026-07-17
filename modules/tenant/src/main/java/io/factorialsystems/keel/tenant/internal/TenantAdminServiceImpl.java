package io.factorialsystems.keel.tenant.internal;

import io.factorialsystems.keel.api.PageResponse;
import io.factorialsystems.keel.idempotency.IdempotencyKey;
import io.factorialsystems.keel.idempotency.IdempotencyStore;
import io.factorialsystems.keel.tenant.Tenant;
import io.factorialsystems.keel.tenant.TenantAdminService;
import io.factorialsystems.keel.tenant.TenantDetail;
import io.factorialsystems.keel.tenant.command.CloseTenant;
import io.factorialsystems.keel.tenant.command.CreateTenant;
import io.factorialsystems.keel.tenant.command.ResumeTenant;
import io.factorialsystems.keel.tenant.command.SuspendTenant;
import io.factorialsystems.keel.tenant.internal.persistence.TenantMapper;
import io.factorialsystems.keel.tenant.internal.persistence.TenantRow;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
class TenantAdminServiceImpl implements TenantAdminService {
  private static final String DONE = "OK";
  private static final int MAX_PAGE = 100;

  private final TenantProvisioner provisioner;
  private final TenantLifecycle lifecycle;
  private final IdempotencyStore idempotency;
  private final TenantMapper tenants;

  TenantAdminServiceImpl(
      TenantProvisioner provisioner,
      TenantLifecycle lifecycle,
      IdempotencyStore idempotency,
      TenantMapper tenants) {
    this.provisioner = provisioner;
    this.lifecycle = lifecycle;
    this.idempotency = idempotency;
    this.tenants = tenants;
  }

  @Override
  public UUID create(CreateTenant command) {
    IdempotencyKey key = new IdempotencyKey(command.idempotencyKey());
    String requestHash = hash(command.name());

    // Reserve the key with a deterministic tenant id BEFORE provisioning. A retry with the same key
    // resolves to the same id and re-runs the (idempotent, resumable) saga to finish a partial
    // provision — it never creates a second tenant.
    UUID tenantId = UUID.fromString(reserve(key, requestHash));
    provisioner.provision(tenantId, command);
    return tenantId;
  }

  private String reserve(IdempotencyKey key, String requestHash) {
    return idempotency.reserve(key, requestHash, UUID.randomUUID().toString());
  }

  @Override
  public void suspend(SuspendTenant command) {
    runOnce(
        command.idempotencyKey(),
        hash(command.tenantId(), "suspend"),
        () -> lifecycle.suspend(command.tenantId(), command.reason()));
  }

  @Override
  public void resume(ResumeTenant command) {
    runOnce(
        command.idempotencyKey(),
        hash(command.tenantId(), "resume"),
        () -> lifecycle.resume(command.tenantId()));
  }

  @Override
  public void close(CloseTenant command) {
    runOnce(
        command.idempotencyKey(),
        hash(command.tenantId(), "close"),
        () -> lifecycle.close(command.tenantId(), command.reason()));
  }

  @Override
  public Optional<Tenant> find(UUID tenantId) {
    return Optional.ofNullable(tenants.findById(tenantId)).map(TenantAdminServiceImpl::toTenant);
  }

  @Override
  public Optional<TenantDetail> findDetail(UUID tenantId) {
    return Optional.ofNullable(tenants.findById(tenantId)).map(TenantAdminServiceImpl::toDetail);
  }

  @Override
  public PageResponse<Tenant> list(UUID cursor, int limit) {
    int pageSize = Math.clamp(limit, 1, MAX_PAGE);
    // Fetch one extra row to know whether a further page exists without a second query.
    List<TenantRow> rows = tenants.list(cursor, pageSize + 1);
    boolean hasMore = rows.size() > pageSize;
    List<Tenant> items =
        rows.stream().limit(pageSize).map(TenantAdminServiceImpl::toTenant).toList();
    String nextCursor = hasMore ? items.get(items.size() - 1).tenantId().toString() : null;
    return new PageResponse<>(items, nextCursor, hasMore);
  }

  private static Tenant toTenant(TenantRow row) {
    return new Tenant(row.tenantId(), row.name(), row.schemaName(), row.state());
  }

  private static TenantDetail toDetail(TenantRow row) {
    return new TenantDetail(
        row.tenantId(),
        row.name(),
        row.schemaName(),
        row.state(),
        row.issuerUri(),
        row.createdAt(),
        row.updatedAt());
  }

  /** Run a void state change once per idempotency key; a replay is a no-op. */
  private void runOnce(String idempotencyKey, String requestHash, Runnable action) {
    IdempotencyKey key = new IdempotencyKey(idempotencyKey);
    if (idempotency.findOutcome(key, requestHash).isPresent()) {
      return;
    }
    action.run();
    idempotency.record(key, requestHash, DONE);
  }

  private static String hash(Object... parts) {
    return Integer.toHexString(Objects.hash(parts));
  }
}
