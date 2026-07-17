package io.factorialsystems.keel.tenant;

import io.factorialsystems.keel.api.PageResponse;
import io.factorialsystems.keel.tenant.command.CloseTenant;
import io.factorialsystems.keel.tenant.command.CreateTenant;
import io.factorialsystems.keel.tenant.command.ResumeTenant;
import io.factorialsystems.keel.tenant.command.SuspendTenant;
import java.util.Optional;
import java.util.UUID;

/** Published API of the control plane. */
public interface TenantAdminService {
  UUID create(CreateTenant command);

  void suspend(SuspendTenant command);

  void resume(ResumeTenant command);

  void close(CloseTenant command);

  /** A single tenant by id, or empty if none. */
  Optional<Tenant> find(UUID tenantId);

  /** A single tenant with fuller detail (issuer + timestamps) for the detail view, or empty. */
  Optional<TenantDetail> findDetail(UUID tenantId);

  /**
   * A keyset page of tenants ordered by id. Pass {@code null} cursor for the first page; the
   * returned {@code nextCursor} (when {@code hasMore}) is the cursor for the next page.
   */
  PageResponse<Tenant> list(UUID cursor, int limit);
}
