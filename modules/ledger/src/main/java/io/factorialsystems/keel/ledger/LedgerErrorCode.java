package io.factorialsystems.keel.ledger;

/**
 * Canonical ledger error codes (ledger-build.md §E). The {@link #wire()} string is the stable
 * machine-readable {@code code} callers branch on (FR-2.11.5); it never changes across versions.
 * {@code idempotency_conflict} is not here - it stays {@code IdempotencyConflictException} from
 * keel-idempotency.
 */
public enum LedgerErrorCode {
  JOURNAL_UNBALANCED("journal_unbalanced", Category.VALIDATION),
  CROSS_ASSET_JOURNAL("cross_asset_journal", Category.VALIDATION),
  MISMATCHED_ASSET("mismatched_asset", Category.VALIDATION),
  NEGATIVE_AMOUNT("negative_amount", Category.VALIDATION),
  INVALID_POSTING_DIRECTION("invalid_posting_direction", Category.VALIDATION),
  INSUFFICIENT_AVAILABLE_BALANCE("insufficient_available_balance", Category.CONFLICT),
  OVERDRAFT_NOT_PERMITTED("overdraft_not_permitted", Category.CONFLICT),
  ACCOUNT_NOT_OPEN("account_not_open", Category.CONFLICT),
  ACCOUNT_FROZEN("account_frozen", Category.CONFLICT),
  ACCOUNT_CLOSED("account_closed", Category.CONFLICT),
  NON_ZERO_BALANCE_ON_CLOSE("non_zero_balance_on_close", Category.CONFLICT),
  HOLD_NOT_FOUND("hold_not_found", Category.NOT_FOUND),
  HOLD_ALREADY_RELEASED("hold_already_released", Category.CONFLICT),
  HOLD_ALREADY_CAPTURED("hold_already_captured", Category.CONFLICT),
  JOURNAL_NOT_FOUND("journal_not_found", Category.NOT_FOUND),
  ALREADY_REVERSED("already_reversed", Category.CONFLICT);

  /** Coarse grouping the API layer maps to an HTTP status (422 / 404 / 409). */
  public enum Category {
    VALIDATION,
    NOT_FOUND,
    CONFLICT
  }

  private final String wire;
  private final Category category;

  LedgerErrorCode(String wire, Category category) {
    this.wire = wire;
    this.category = category;
  }

  public String wire() {
    return wire;
  }

  public Category category() {
    return category;
  }
}
