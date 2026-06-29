package io.factorialsystems.keel.tenant.exceptions;

import java.util.UUID;

/**
 * Provisioning failed and was compensated (rolled back). The API layer maps this to HTTP 502/500.
 */
public class TenantProvisioningException extends RuntimeException {
  private final UUID tenantId;

  public TenantProvisioningException(UUID tenantId, Throwable cause) {
    super("provisioning failed and was rolled back for tenant " + tenantId, cause);
    this.tenantId = tenantId;
  }

  /** The id of the tenant whose provisioning failed (now in the FAILED state). */
  public UUID tenantId() {
    return tenantId;
  }
}
