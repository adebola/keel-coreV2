package io.factorialsystems.keel.app.tenantadmin.api;

import io.factorialsystems.keel.app.tenantadmin.stats.TenantStats;

/**
 * Vital stats for a tenant. {@code realmUsers} is {@code null} when the Keycloak user count is
 * unavailable (realm missing / Keycloak down / offline dev), so the view can degrade gracefully.
 * Returned by {@code GET /v1/tenants/{id}/stats}.
 */
public record TenantStatsResponse(long openAccounts, Long realmUsers) {

  static TenantStatsResponse from(TenantStats stats) {
    return new TenantStatsResponse(stats.openAccounts(), stats.realmUsers());
  }
}
