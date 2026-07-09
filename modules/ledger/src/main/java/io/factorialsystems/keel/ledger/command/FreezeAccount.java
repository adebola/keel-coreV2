package io.factorialsystems.keel.ledger.command;

import java.util.UUID;

/** OPEN -> FROZEN (FR-2.1.3). */
public record FreezeAccount(String idempotencyKey, UUID accountId, String reason) {}
