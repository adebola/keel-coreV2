package io.factorialsystems.keel.app.tenantadmin.api;

import io.factorialsystems.keel.tenant.TenantDetail;
import java.time.Instant;

/**
 * Detail view of a tenant: the list fields plus the Keycloak realm name and lifecycle timestamps.
 * Returned by {@code GET /v1/tenants/{id}}.
 */
public record TenantDetailResponse(
    String id,
    String name,
    String schemaName,
    String state,
    String realmName,
    Instant createdAt,
    Instant updatedAt) {

  static TenantDetailResponse from(TenantDetail t) {
    return new TenantDetailResponse(
        t.tenantId().toString(),
        t.name(),
        t.schemaName(),
        t.state().name(),
        "tenant-"
            + t.tenantId(), // realm = tenant = schema (ADR-0011); the provisioner's convention
        t.createdAt(),
        t.updatedAt());
  }
}
