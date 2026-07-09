package io.factorialsystems.keel.ledger.event;

import java.math.BigInteger;
import java.util.UUID;

/**
 * One journal leg as carried on the wire. Flat primitives by design: event payloads serialise with
 * Jackson and replay for years, so they never embed rich domain types like Money. {@code sequence}
 * is the account's gap-free posting sequence; {@code balanceAfterMinor} the running balance witness
 * (FR-2.5.4).
 */
public record PostingLeg(
    UUID accountId,
    String direction,
    BigInteger amountMinor,
    String assetCode,
    long sequence,
    BigInteger balanceAfterMinor) {}
