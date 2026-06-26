package io.factorialsystems.keel.tenant.internal;

import io.factorialsystems.keel.idempotency.IdempotencyKey;
import io.factorialsystems.keel.idempotency.IdempotencyStore;
import io.factorialsystems.keel.tenant.TenantAdminService;
import io.factorialsystems.keel.tenant.command.CloseTenant;
import io.factorialsystems.keel.tenant.command.CreateTenant;
import io.factorialsystems.keel.tenant.command.ResumeTenant;
import io.factorialsystems.keel.tenant.command.SuspendTenant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
class TenantAdminServiceImpl implements TenantAdminService {

  private static final String DONE = "OK";

  private final TenantProvisioner provisioner;
  private final TenantLifecycle lifecycle;
  private final IdempotencyStore idempotency;

  TenantAdminServiceImpl(
      TenantProvisioner provisioner, TenantLifecycle lifecycle, IdempotencyStore idempotency) {
    this.provisioner = provisioner;
    this.lifecycle = lifecycle;
    this.idempotency = idempotency;
  }

  @Override
  public UUID create(CreateTenant command) {
    IdempotencyKey key = new IdempotencyKey(command.idempotencyKey());
    String requestHash = hash(command.name());

    Optional<String> prior = idempotency.findOutcome(key, requestHash);
    if (prior.isPresent()) {
      return UUID.fromString(prior.get());
    }

    UUID tenantId = provisioner.provision(command);
    idempotency.record(key, requestHash, tenantId.toString());
    return tenantId;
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
