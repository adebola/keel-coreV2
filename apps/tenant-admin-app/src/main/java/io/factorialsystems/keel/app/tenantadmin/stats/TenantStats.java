package io.factorialsystems.keel.app.tenantadmin.stats;

/**
 * Vital stats for a tenant. {@code openAccounts} is the event-sourced ledger-account projection
 * count; {@code realmUsers} is the live Keycloak realm user count, or {@code null} when
 * unavailable.
 */
public record TenantStats(long openAccounts, Long realmUsers) {}
