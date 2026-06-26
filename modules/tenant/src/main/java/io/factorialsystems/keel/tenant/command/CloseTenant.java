package io.factorialsystems.keel.tenant.command;

import java.util.UUID;

/** Close a tenant (ACTIVE | SUSPENDED -> CLOSED); starts the 30-day retention window. */
public record CloseTenant(String idempotencyKey, UUID tenantId, String reason) {}
