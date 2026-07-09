package io.factorialsystems.keel.ledger;

import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.Money;
import java.time.Instant;
import java.util.UUID;

/**
 * Account metadata view. {@code accountId} is opaque; {@code displayNumber} is the human-meaningful
 * number for statements and returns (FR-2.1.8). {@code overdraftFloor} is the magnitude below zero
 * the account may reach (zero Money = no overdraft, FR-2.5.6).
 */
public record LedgerAccount(
    UUID accountId,
    String displayNumber,
    String classification,
    Asset asset,
    Direction normalSide,
    AccountState state,
    Money overdraftFloor,
    Instant createdAt) {}
