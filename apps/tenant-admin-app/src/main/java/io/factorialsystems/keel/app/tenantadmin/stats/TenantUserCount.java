package io.factorialsystems.keel.app.tenantadmin.stats;

import java.util.UUID;

/**
 * Port for the number of users in a tenant's Keycloak realm. A real implementation calls the
 * Keycloak admin API; a stub returns {@code null} (unknown) for offline dev / tests where no
 * Keycloak is available. Returning {@code null} lets the stats view degrade gracefully.
 */
public interface TenantUserCount {

  /**
   * Users in the tenant's realm, or {@code null} if unavailable (realm missing / Keycloak down).
   */
  Long forTenant(UUID tenantId);
}
