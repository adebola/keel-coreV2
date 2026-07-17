package io.factorialsystems.keel.tenant;

import java.time.Instant;
import java.util.UUID;

/**
 * A single tenant with the fuller detail an operator's detail view needs - the issuer URI (Keycloak
 * realm) and lifecycle timestamps that the lightweight list {@link Tenant} record omits.
 */
public record TenantDetail(
    UUID tenantId,
    String name,
    String schemaName,
    TenantState state,
    String issuerUri,
    Instant createdAt,
    Instant updatedAt) {}
