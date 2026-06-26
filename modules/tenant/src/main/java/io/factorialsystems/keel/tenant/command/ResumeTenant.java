package io.factorialsystems.keel.tenant.command;

import java.util.UUID;

/** Resume a suspended tenant (SUSPENDED -> ACTIVE). */
public record ResumeTenant(String idempotencyKey, UUID tenantId) {}
