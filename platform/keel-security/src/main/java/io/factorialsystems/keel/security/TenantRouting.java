package io.factorialsystems.keel.security;

/** Routing metadata for one tenant, resolved from the catalog registry. */
public record TenantRouting(String tenantId, String schemaName, String state, String issuerUri) {
  public boolean isActive() {
    return "ACTIVE".equals(state);
  }
}
