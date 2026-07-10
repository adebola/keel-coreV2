package io.factorialsystems.keel.ledger.internal.persistence;

import java.math.BigInteger;
import java.time.Instant;
import java.util.UUID;

/**
 * Ledger_account joined with ledger_asset. Asset class plus scale come from the registry, so the
 * Asset is reconstructed from governed data, never guessed from the code alone.
 */
public record AccountRow(
    UUID accountId,
    String displayNumber,
    String classification,
    String assetCode,
    String assetClass,
    int scale,
    String normalSide,
    String state,
    BigInteger overdraftFloorMinor,
    Instant createdAt) {}
