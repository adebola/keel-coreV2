package io.factorialsystems.keel.ledger;

/** A posting is either a debit or a credit. Amounts are always non-negative. */
public enum Direction {
  DEBIT,
  CREDIT
}
