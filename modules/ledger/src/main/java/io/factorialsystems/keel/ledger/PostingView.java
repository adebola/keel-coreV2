package io.factorialsystems.keel.ledger;

import io.factorialsystems.keel.money.Money;
import java.util.UUID;

/** One leg of a posted journal as stored, with balance witness and per-account sequence. */
public record PostingView(
    UUID accountId, Direction direction, Money amount, Money balanceAfter, long sequence) {}
