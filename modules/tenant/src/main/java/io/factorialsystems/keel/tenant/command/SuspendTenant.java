package io.factorialsystems.keel.tenant.command;

import java.util.UUID;

public record SuspendTenant(String idempotencyKey, UUID tenantId, String reason) {}
