package io.factorialsystems.keel.ledger.command;

import java.util.UUID;

/** {OPEN, FROZEN} -> CLOSED; requires a zero posted balance and no live holds (FR-2.1.4). */
public record CloseAccount(String idempotencyKey, UUID accountId, String reason) {}
