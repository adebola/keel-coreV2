package io.factorialsystems.keel.ledger;

import io.factorialsystems.keel.money.Money;
import java.util.UUID;

/** One leg of a journal: a debit or credit of a Money amount against one account. */
public record PostingLine(UUID accountId, Direction direction, Money amount) {}
