package io.factorialsystems.keel.ledger.command;

import java.util.UUID;

/** FROZEN -> OPEN (FR-2.1.3). */
public record UnfreezeAccount(String idempotencyKey, UUID accountId, String reason) {}
