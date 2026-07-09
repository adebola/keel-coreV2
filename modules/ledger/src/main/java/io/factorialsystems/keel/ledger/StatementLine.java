package io.factorialsystems.keel.ledger;

import io.factorialsystems.keel.money.Money;
import java.time.Instant;
import java.util.UUID;

/**
 * One statement line: a posting with its running balance (FR-2.5.4). {@code sequence} is the
 * account's gap-free posting sequence and the statement cursor.
 */
public record StatementLine(
    long sequence,
    UUID journalId,
    Instant postedAt,
    Direction direction,
    Money amount,
    Money balanceAfter,
    String description) {}
