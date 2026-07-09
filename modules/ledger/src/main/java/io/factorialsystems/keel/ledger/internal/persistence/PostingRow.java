package io.factorialsystems.keel.ledger.internal.persistence;

import java.math.BigInteger;
import java.time.Instant;
import java.util.UUID;

/** ledger_posting row: unsigned amount + direction, running balance witness, per-account seq. */
public record PostingRow(
    UUID postingId,
    UUID journalId,
    UUID accountId,
    String direction,
    BigInteger amountMinor,
    String assetCode,
    BigInteger balanceAfter,
    long sequence,
    Instant postedAt) {}
