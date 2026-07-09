package io.factorialsystems.keel.ledger;

import io.factorialsystems.keel.money.Money;
import java.util.UUID;

/**
 * Current balance served from the materialised row (FR-2.5.2). {@code available} = posted - held +
 * permitted overdraft (FR-2.5.3). {@code version} increments on every posting to the account.
 */
public record BalanceView(
    UUID accountId, Money posted, Money held, Money available, long version) {}
