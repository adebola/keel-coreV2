package io.factorialsystems.keel.ledger.internal;

import io.factorialsystems.keel.api.PageResponse;
import io.factorialsystems.keel.ledger.BalanceView;
import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.JournalView;
import io.factorialsystems.keel.ledger.LedgerErrorCode;
import io.factorialsystems.keel.ledger.LedgerException;
import io.factorialsystems.keel.ledger.LedgerQueryService;
import io.factorialsystems.keel.ledger.PostingView;
import io.factorialsystems.keel.ledger.StatementLine;
import io.factorialsystems.keel.ledger.internal.persistence.AccountRow;
import io.factorialsystems.keel.ledger.internal.persistence.BalanceRow;
import io.factorialsystems.keel.ledger.internal.persistence.JournalRow;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerAccountMapper;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerBalanceMapper;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerJournalMapper;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerPostingMapper;
import io.factorialsystems.keel.ledger.internal.persistence.PostingRow;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.AssetClass;
import io.factorialsystems.keel.money.Money;
import java.math.BigInteger;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side (FR-2.11.3): current balance from the materialised row (never a re-fold), as-of balance
 * as a fold over postings, statements by keyset cursor over the append-only log.
 */
@Service
@Transactional(readOnly = true)
class LedgerQueryServiceImpl implements LedgerQueryService {

  private final LedgerAccountMapper accounts;
  private final LedgerBalanceMapper balances;
  private final LedgerJournalMapper journals;
  private final LedgerPostingMapper postings;

  LedgerQueryServiceImpl(
      LedgerAccountMapper accounts,
      LedgerBalanceMapper balances,
      LedgerJournalMapper journals,
      LedgerPostingMapper postings) {
    this.accounts = accounts;
    this.balances = balances;
    this.journals = journals;
    this.postings = postings;
  }

  @Override
  public BalanceView balance(UUID accountId) {
    AccountRow account = requireAccount(accountId);
    BalanceRow row = balances.findByAccountId(accountId);
    Asset asset = assetOf(account);
    BigInteger available =
        row.postedMinor().subtract(row.holdMinor()).add(account.overdraftFloorMinor());
    return new BalanceView(
        accountId,
        Money.ofMinor(row.postedMinor(), asset),
        Money.ofMinor(row.holdMinor(), asset),
        Money.ofMinor(available, asset),
        row.version());
  }

  @Override
  public Money balanceAsOf(UUID accountId, Instant asOf) {
    AccountRow account = requireAccount(accountId);
    return Money.ofMinor(postings.foldAsOf(accountId, asOf), assetOf(account));
  }

  @Override
  public PageResponse<StatementLine> statement(UUID accountId, String cursor, int limit) {
    AccountRow account = requireAccount(accountId);
    Asset asset = assetOf(account);
    int pageSize = Math.clamp(limit, 1, 500);
    Long before = cursor == null || cursor.isBlank() ? null : Long.valueOf(cursor);
    List<PostingRow> rows = postings.statementPage(accountId, before, pageSize + 1);
    boolean hasMore = rows.size() > pageSize;
    List<PostingRow> page = hasMore ? rows.subList(0, pageSize) : rows;
    List<StatementLine> lines =
        page.stream()
            .map(
                row ->
                    new StatementLine(
                        row.sequence(),
                        row.journalId(),
                        row.postedAt(),
                        Direction.valueOf(row.direction()),
                        Money.ofMinor(row.amountMinor(), asset),
                        Money.ofMinor(row.balanceAfter(), asset),
                        descriptionOf(row.journalId())))
            .toList();
    String nextCursor =
        hasMore && !page.isEmpty() ? Long.toString(page.get(page.size() - 1).sequence()) : null;
    return new PageResponse<>(lines, nextCursor, hasMore);
  }

  @Override
  public Optional<JournalView> journal(UUID journalId) {
    JournalRow row = journals.findById(journalId);
    if (row == null) {
      return Optional.empty();
    }
    JournalRow reversedBy = journals.findReversalOf(journalId);
    List<PostingView> legs =
        postings.findByJournal(journalId).stream()
            .map(
                p -> {
                  Asset asset = assetOf(accounts.findById(p.accountId()));
                  return new PostingView(
                      p.accountId(),
                      Direction.valueOf(p.direction()),
                      Money.ofMinor(p.amountMinor(), asset),
                      Money.ofMinor(p.balanceAfter(), asset),
                      p.sequence());
                })
            .toList();
    return Optional.of(
        new JournalView(
            row.journalId(),
            row.correlationId(),
            row.reverses(),
            reversedBy == null ? null : reversedBy.journalId(),
            row.description(),
            row.postedAt(),
            legs));
  }

  private AccountRow requireAccount(UUID accountId) {
    AccountRow account = accounts.findById(accountId);
    if (account == null) {
      throw new LedgerException(
          LedgerErrorCode.ACCOUNT_NOT_OPEN,
          "account does not exist",
          Map.of("accountId", accountId));
    }
    return account;
  }

  private static Asset assetOf(AccountRow account) {
    return new Asset(
        account.assetCode(), AssetClass.valueOf(account.assetClass()), account.scale());
  }

  private String descriptionOf(UUID journalId) {
    JournalRow journal = journals.findById(journalId);
    return journal == null ? null : journal.description();
  }
}
