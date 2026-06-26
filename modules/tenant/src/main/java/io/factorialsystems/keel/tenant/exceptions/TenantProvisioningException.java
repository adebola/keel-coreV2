package io.factorialsystems.keel.tenant.exceptions;

import java.util.UUID;

/**
 * Provisioning failed and was compensated (rolled back). The API layer maps this to HTTP 502/500.
 */
public class TenantProvisioningException extends RuntimeException {
  public TenantProvisioningException(UUID tenantId, Throwable cause) {
    super("provisioning failed and was rolled back for tenant " + tenantId, cause);
  }
}
