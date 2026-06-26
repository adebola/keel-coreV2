package io.factorialsystems.keel.tenant;

import java.util.UUID;

public record Tenant(UUID tenantId, String name, String schemaName, TenantState state) {}
