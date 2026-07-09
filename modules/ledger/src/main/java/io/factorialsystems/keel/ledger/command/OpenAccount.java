package io.factorialsystems.keel.ledger.command;

import io.factorialsystems.keel.ledger.Direction;
import java.math.BigInteger;

/**
 * Open a ledger account fixed to one asset and one normal side (FR-2.1.1). {@code
 * overdraftFloorMinor} is the magnitude below zero the account may reach; null means 0 (no
 * overdraft, FR-2.5.6). {@code classification} is a tenant-defined label (FR-2.1.5).
 */
public record OpenAccount(
    String idempotencyKey,
    String displayNumber,
    String classification,
    String assetCode,
    Direction normalSide,
    BigInteger overdraftFloorMinor) {}
