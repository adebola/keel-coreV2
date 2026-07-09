package io.factorialsystems.keel.ledger.internal.persistence;

import java.math.BigInteger;
import java.time.Instant;
import java.util.UUID;

/** ledger_hold row (state machine PLACED -> RELEASED | CAPTURED). */
public record HoldRow(
    UUID holdId,
    UUID accountId,
    BigInteger amountMinor,
    String assetCode,
    String state,
    String reason,
    UUID correlationId,
    Instant placedAt) {}
