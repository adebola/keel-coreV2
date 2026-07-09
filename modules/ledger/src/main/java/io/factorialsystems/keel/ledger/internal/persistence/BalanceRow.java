package io.factorialsystems.keel.ledger.internal.persistence;

import java.math.BigInteger;
import java.util.UUID;

/** ledger_balance as read under FOR UPDATE. lastSequence is the per-account sequence allocator. */
public record BalanceRow(
    UUID accountId,
    String assetCode,
    BigInteger postedMinor,
    BigInteger holdMinor,
    long lastSequence,
    long version) {}
