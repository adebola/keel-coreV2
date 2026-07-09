package io.factorialsystems.keel.app.core.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.factorialsystems.keel.app.core.AbstractLedgerIT;
import io.factorialsystems.keel.idempotency.IdempotencyConflictException;
import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.LedgerAccountService;
import io.factorialsystems.keel.ledger.LedgerErrorCode;
import io.factorialsystems.keel.ledger.LedgerException;
import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.ledger.command.CloseAccount;
import io.factorialsystems.keel.ledger.command.FreezeAccount;
import io.factorialsystems.keel.ledger.command.OpenAccount;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.Money;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LedgerPostingIT extends AbstractLedgerIT {

  @Autowired LedgerService ledger;
  @Autowired LedgerAccountService accounts;
  @Autowired JdbcTemplate jdbc;

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private UUID open(Direction normalSide, BigInteger floor) {
    return accounts.open(
        new OpenAccount(key(), "DN-" + UUID.randomUUID(), "test", "NGN", normalSide, floor));
  }

  /** DEBIT-normal cash account + CREDIT-normal deposit account, funded by one journal. */
  private UUID[] fundedPair(long minor) {
    UUID cash = open(Direction.DEBIT, null);
    UUID deposit = open(Direction.CREDIT, null);
    ledger.post(
        new PostJournal(
            key(),
            "fund",
            null,
            List.of(
                new PostingLine(cash, Direction.DEBIT, Money.ofMinor(minor, Asset.NGN)),
                new PostingLine(deposit, Direction.CREDIT, Money.ofMinor(minor, Asset.NGN)))));
    return new UUID[] {cash, deposit};
  }

  private BigInteger posted(UUID accountId) {
    return jdbc.queryForObject(
            "SELECT posted_minor FROM ledger_balance WHERE account_id = ?",
            BigDecimal.class,
            accountId)
        .toBigInteger();
  }

  @Test
  void postsABalancedJournalAndProjectsBalancesAtomically() {
    UUID[] pair = fundedPair(100_000);
    assertThat(posted(pair[0])).isEqualTo(BigInteger.valueOf(100_000));
    assertThat(posted(pair[1])).isEqualTo(BigInteger.valueOf(100_000));

    // Postings carry balance_after and gap-free sequence 1..n (FR-2.5.4, FR-2.8.4).
    List<Map<String, Object>> legs =
        jdbc.queryForList(
            "SELECT sequence, balance_after FROM ledger_posting WHERE account_id = ?"
                + " ORDER BY sequence",
            pair[0]);
    assertThat(legs).hasSize(1);
    assertThat(((Number) legs.get(0).get("sequence")).longValue()).isEqualTo(1L);
    assertThat(((BigDecimal) legs.get(0).get("balance_after")).toBigInteger())
        .isEqualTo(BigInteger.valueOf(100_000));

    // Event + outbox in the same transaction (FR-2.3.4, FR-2.4.1).
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM ledger_event WHERE type = 'ledger.journal.posted'",
                Integer.class))
        .isGreaterThanOrEqualTo(1);
  }

  @Test
  void journalIdempotencyReplayReturnsSameJournalWithoutDoublePosting() {
    UUID[] pair = fundedPair(50_000);
    PostJournal transfer =
        new PostJournal(
            key(),
            "transfer",
            null,
            List.of(
                new PostingLine(pair[1], Direction.DEBIT, Money.ofMinor(10_000, Asset.NGN)),
                new PostingLine(pair[0], Direction.CREDIT, Money.ofMinor(10_000, Asset.NGN))));
    UUID first = ledger.post(transfer);
    UUID replay = ledger.post(transfer);
    assertThat(replay).isEqualTo(first);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM ledger_posting WHERE journal_id = ?", Integer.class, first))
        .isEqualTo(2);
    // Balance moved exactly once.
    assertThat(posted(pair[1])).isEqualTo(BigInteger.valueOf(40_000));
  }

  @Test
  void reusedKeyWithDifferentJournalConflicts() {
    UUID[] pair = fundedPair(50_000);
    String key = key();
    ledger.post(
        new PostJournal(
            key,
            "a",
            null,
            List.of(
                new PostingLine(pair[1], Direction.DEBIT, Money.ofMinor(1_000, Asset.NGN)),
                new PostingLine(pair[0], Direction.CREDIT, Money.ofMinor(1_000, Asset.NGN)))));
    assertThatThrownBy(
            () ->
                ledger.post(
                    new PostJournal(
                        key,
                        "b",
                        null,
                        List.of(
                            new PostingLine(
                                pair[1], Direction.DEBIT, Money.ofMinor(2_000, Asset.NGN)),
                            new PostingLine(
                                pair[0], Direction.CREDIT, Money.ofMinor(2_000, Asset.NGN))))))
        .isInstanceOf(IdempotencyConflictException.class);
  }

  @Test
  void tenLegJournalCommitsAtomicallyWithPerAccountSequences() {
    UUID cash = open(Direction.DEBIT, null);
    List<PostingLine> legs = new ArrayList<>();
    List<UUID> deposits = new ArrayList<>();
    for (int i = 0; i < 9; i++) {
      UUID deposit = open(Direction.CREDIT, null);
      deposits.add(deposit);
      legs.add(new PostingLine(deposit, Direction.CREDIT, Money.ofMinor(1_000, Asset.NGN)));
    }
    legs.add(new PostingLine(cash, Direction.DEBIT, Money.ofMinor(9_000, Asset.NGN)));
    UUID journalId = ledger.post(new PostJournal(key(), "batch", null, legs));
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM ledger_posting WHERE journal_id = ?",
                Integer.class,
                journalId))
        .isEqualTo(10);
    for (UUID deposit : deposits) {
      assertThat(posted(deposit)).isEqualTo(BigInteger.valueOf(1_000));
    }
  }

  @Test
  void materialisedBalanceEqualsTheFoldOfPostings() {
    UUID[] pair = fundedPair(200_000);
    for (int i = 1; i <= 5; i++) {
      ledger.post(
          new PostJournal(
              key(),
              "mv-" + i,
              null,
              List.of(
                  new PostingLine(pair[1], Direction.DEBIT, Money.ofMinor(i * 100, Asset.NGN)),
                  new PostingLine(pair[0], Direction.CREDIT, Money.ofMinor(i * 100, Asset.NGN)))));
    }
    for (UUID account : pair) {
      BigInteger fold =
          jdbc.queryForObject(
                  """
                  SELECT COALESCE(SUM(CASE WHEN p.direction = a.normal_side THEN p.amount_minor
                                           ELSE -p.amount_minor END), 0)
                  FROM ledger_posting p JOIN ledger_account a ON a.account_id = p.account_id
                  WHERE p.account_id = ?
                  """,
                  BigDecimal.class,
                  account)
              .toBigInteger();
      assertThat(posted(account)).isEqualTo(fold);
    }
  }

  // --- canonical rejections (§E) ---

  private static LedgerErrorCode codeOf(Throwable t) {
    return ((LedgerException) t).code();
  }

  @Test
  void rejectsUnbalancedCrossAssetNegativeAndSingleLegJournals() {
    UUID[] pair = fundedPair(10_000);
    assertThatThrownBy(
            () ->
                ledger.post(
                    new PostJournal(
                        key(),
                        "unbalanced",
                        null,
                        List.of(
                            new PostingLine(
                                pair[1], Direction.DEBIT, Money.ofMinor(100, Asset.NGN)),
                            new PostingLine(
                                pair[0], Direction.CREDIT, Money.ofMinor(99, Asset.NGN))))))
        .matches(t -> codeOf(t) == LedgerErrorCode.JOURNAL_UNBALANCED);
    assertThatThrownBy(
            () ->
                ledger.post(
                    new PostJournal(
                        key(),
                        "cross",
                        null,
                        List.of(
                            new PostingLine(
                                pair[1], Direction.DEBIT, Money.ofMinor(100, Asset.NGN)),
                            new PostingLine(
                                pair[0], Direction.CREDIT, Money.ofMinor(100, Asset.C_NGN))))))
        .matches(t -> codeOf(t) == LedgerErrorCode.CROSS_ASSET_JOURNAL);
    assertThatThrownBy(
            () ->
                ledger.post(
                    new PostJournal(
                        key(),
                        "negative",
                        null,
                        List.of(
                            new PostingLine(
                                pair[1], Direction.DEBIT, Money.ofMinor(-100, Asset.NGN)),
                            new PostingLine(
                                pair[0], Direction.CREDIT, Money.ofMinor(-100, Asset.NGN))))))
        .matches(t -> codeOf(t) == LedgerErrorCode.NEGATIVE_AMOUNT);
    assertThatThrownBy(
            () ->
                ledger.post(
                    new PostJournal(
                        key(),
                        "single",
                        null,
                        List.of(
                            new PostingLine(
                                pair[1], Direction.DEBIT, Money.ofMinor(0, Asset.NGN))))))
        .matches(t -> codeOf(t) == LedgerErrorCode.JOURNAL_UNBALANCED);
    // Nothing persisted from any rejection: shape checks precede all writes.
  }

  @Test
  void rejectsWrongAssetAgainstTheAccountsFixedAsset() {
    // All-cNGN journal (passes single-asset check) against NGN accounts.
    UUID[] pair = fundedPair(10_000);
    assertThatThrownBy(
            () ->
                ledger.post(
                    new PostJournal(
                        key(),
                        "wrong-asset",
                        null,
                        List.of(
                            new PostingLine(
                                pair[1], Direction.DEBIT, Money.ofMinor(100, Asset.C_NGN)),
                            new PostingLine(
                                pair[0], Direction.CREDIT, Money.ofMinor(100, Asset.C_NGN))))))
        .matches(t -> codeOf(t) == LedgerErrorCode.MISMATCHED_ASSET);
  }

  @Test
  void rejectsPostingsToMissingFrozenAndClosedAccounts() {
    UUID[] pair = fundedPair(10_000);
    UUID ghost = UUID.randomUUID();
    assertThatThrownBy(
            () ->
                ledger.post(
                    new PostJournal(
                        key(),
                        "ghost",
                        null,
                        List.of(
                            new PostingLine(ghost, Direction.DEBIT, Money.ofMinor(100, Asset.NGN)),
                            new PostingLine(
                                pair[0], Direction.CREDIT, Money.ofMinor(100, Asset.NGN))))))
        .matches(t -> codeOf(t) == LedgerErrorCode.ACCOUNT_NOT_OPEN);

    UUID frozen = open(Direction.CREDIT, null);
    accounts.freeze(new FreezeAccount(key(), frozen, "review"));
    assertThatThrownBy(
            () ->
                ledger.post(
                    new PostJournal(
                        key(),
                        "to-frozen",
                        null,
                        List.of(
                            new PostingLine(frozen, Direction.CREDIT, Money.ofMinor(1, Asset.NGN)),
                            new PostingLine(
                                pair[1], Direction.DEBIT, Money.ofMinor(1, Asset.NGN))))))
        .matches(t -> codeOf(t) == LedgerErrorCode.ACCOUNT_FROZEN);

    UUID closed = open(Direction.CREDIT, null);
    accounts.close(new CloseAccount(key(), closed, "bye"));
    assertThatThrownBy(
            () ->
                ledger.post(
                    new PostJournal(
                        key(),
                        "to-closed",
                        null,
                        List.of(
                            new PostingLine(closed, Direction.CREDIT, Money.ofMinor(1, Asset.NGN)),
                            new PostingLine(
                                pair[1], Direction.DEBIT, Money.ofMinor(1, Asset.NGN))))))
        .matches(t -> codeOf(t) == LedgerErrorCode.ACCOUNT_CLOSED);
  }

  @Test
  void enforcesAvailabilityWithDeterministicCodes() {
    // No overdraft permission, posted balance would go negative -> overdraft_not_permitted.
    UUID[] pair = fundedPair(1_000);
    assertThatThrownBy(
            () ->
                ledger.post(
                    new PostJournal(
                        key(),
                        "overdraw",
                        null,
                        List.of(
                            new PostingLine(
                                pair[1], Direction.DEBIT, Money.ofMinor(1_500, Asset.NGN)),
                            new PostingLine(
                                pair[0], Direction.CREDIT, Money.ofMinor(1_500, Asset.NGN))))))
        .matches(t -> codeOf(t) == LedgerErrorCode.OVERDRAFT_NOT_PERMITTED);
    assertThat(posted(pair[1])).isEqualTo(BigInteger.valueOf(1_000)); // untouched

    // Permitted floor of 200 breached -> insufficient_available_balance. The counterparty is a
    // CREDIT-normal account so its leg only ever increases - the check isolates 'overdraftable'.
    UUID cash = open(Direction.DEBIT, null);
    UUID overdraftable = open(Direction.CREDIT, BigInteger.valueOf(200));
    UUID sink = open(Direction.CREDIT, null);
    ledger.post(
        new PostJournal(
            key(),
            "fund",
            null,
            List.of(
                new PostingLine(cash, Direction.DEBIT, Money.ofMinor(1_000, Asset.NGN)),
                new PostingLine(
                    overdraftable, Direction.CREDIT, Money.ofMinor(1_000, Asset.NGN)))));
    assertThatThrownBy(
            () ->
                ledger.post(
                    new PostJournal(
                        key(),
                        "breach-floor",
                        null,
                        List.of(
                            new PostingLine(
                                overdraftable, Direction.DEBIT, Money.ofMinor(1_500, Asset.NGN)),
                            new PostingLine(
                                sink, Direction.CREDIT, Money.ofMinor(1_500, Asset.NGN))))))
        .matches(t -> codeOf(t) == LedgerErrorCode.INSUFFICIENT_AVAILABLE_BALANCE);

    // Within the floor: allowed to go negative by up to 200.
    ledger.post(
        new PostJournal(
            key(),
            "use-floor",
            null,
            List.of(
                new PostingLine(overdraftable, Direction.DEBIT, Money.ofMinor(1_200, Asset.NGN)),
                new PostingLine(sink, Direction.CREDIT, Money.ofMinor(1_200, Asset.NGN)))));
    assertThat(posted(overdraftable)).isEqualTo(BigInteger.valueOf(-200));
  }

  @Test
  void closingAnAccountWithBalanceIsRejected() {
    UUID[] pair = fundedPair(5_000);
    assertThatThrownBy(() -> accounts.close(new CloseAccount(key(), pair[1], "bye")))
        .matches(t -> codeOf(t) == LedgerErrorCode.NON_ZERO_BALANCE_ON_CLOSE);
  }
}
