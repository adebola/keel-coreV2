package io.factorialsystems.keel.tenant.exceptions;

import java.util.UUID;

/** No tenant exists with the given id. The API layer maps this to HTTP 404. */
public class TenantNotFoundException extends RuntimeException {
  public TenantNotFoundException(UUID tenantId) {
    super("tenant not found: " + tenantId);
  }
}
