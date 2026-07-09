package io.factorialsystems.keel.ledger;

/** Account lifecycle (FR-2.1.3): OPEN -> FROZEN (reversible) -> CLOSED (terminal). */
public enum AccountState {
  OPEN,
  FROZEN,
  CLOSED
}
