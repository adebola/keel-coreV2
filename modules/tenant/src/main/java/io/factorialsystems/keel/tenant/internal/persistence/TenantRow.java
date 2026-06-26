package io.factorialsystems.keel.tenant.internal.persistence;

import io.factorialsystems.keel.tenant.TenantState;
import java.time.Instant;
import java.util.UUID;

/**
 * The full {@code catalog.tenant} row. Richer than the public {@code Tenant} api record (it carries
 * issuer + timestamps), so it stays inside the module's persistence layer.
 */
public record TenantRow(
    UUID tenantId,
    String name,
    String schemaName,
    String issuerUri,
    TenantState state,
    Instant createdAt,
    Instant updatedAt) {}
