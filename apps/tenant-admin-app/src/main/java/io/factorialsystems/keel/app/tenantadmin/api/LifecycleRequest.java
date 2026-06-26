package io.factorialsystems.keel.app.tenantadmin.api;

/** Optional body of suspend/close carrying a human reason for the audit trail. */
public record LifecycleRequest(String reason) {}
