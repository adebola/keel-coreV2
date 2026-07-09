package io.factorialsystems.keel.ledger.command;

import io.factorialsystems.keel.money.Money;
import java.util.UUID;

/**
 * Place a hold against an account's available balance (FR-2.6.1). {@code correlationId} ties the
 * hold to the authorisation flow that caused it; may be null.
 */
public record PlaceHold(
    String idempotencyKey, UUID accountId, Money amount, String reason, UUID correlationId) {}
