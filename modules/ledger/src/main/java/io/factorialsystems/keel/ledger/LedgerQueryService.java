package io.factorialsystems.keel.ledger;

import io.factorialsystems.keel.api.PageResponse;
import io.factorialsystems.keel.money.Money;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Published read API (FR-2.11.3). Queries never change state (FR-2.11.1). Statements paginate by
 * cursor over the append-only log - never offset (ADR-0006).
 */
public interface LedgerQueryService {

  /** Current balance from the materialised row - O(1) in history length (FR-2.5.2). */
  BalanceView balance(UUID accountId);

  /**
   * Posted balance as at a historical instant, folded from the account's postings (FR-2.9.1). Holds
   * are not reconstructed as-of; this is the posted balance only.
   */
  Money balanceAsOf(UUID accountId, Instant asOf);

  /**
   * Statement lines newest-first with running balance. {@code cursor} is the {@code nextCursor} of
   * the previous page (null for the first page).
   */
  PageResponse<StatementLine> statement(UUID accountId, String cursor, int limit);

  /** A journal with its postings and reversal linkage. */
  Optional<JournalView> journal(UUID journalId);
}
