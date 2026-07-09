package io.factorialsystems.keel.app.core.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.factorialsystems.keel.app.core.AbstractLedgerIT;
import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.LedgerAccountService;
import io.factorialsystems.keel.ledger.LedgerErrorCode;
import io.factorialsystems.keel.ledger.LedgerException;
import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.ledger.command.FreezeAccount;
import io.factorialsystems.keel.ledger.command.OpenAccount;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.ledger.command.ReverseJournal;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.Money;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LedgerReversalIT extends AbstractLedgerIT {

  @Autowired LedgerService ledger;
  @Autowired LedgerAccountService accounts;
  @Autowired JdbcTemplate jdbc;

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private static LedgerErrorCode codeOf(Throwable t) {
    return ((LedgerException) t).code();
  }

  private UUID open(Direction side) {
    return accounts.open(
        new OpenAccount(key(), "DN-" + UUID.randomUUID(), "test", "NGN", side, null));
  }

  private UUID post(UUID debitAccount, UUID creditAccount, long minor) {
    return ledger.post(
        new PostJournal(
            key(),
            "journal",
            null,
            List.of(
                new PostingLine(debitAccount, Direction.DEBIT, Money.ofMinor(minor, Asset.NGN)),
                new PostingLine(
                    creditAccount, Direction.CREDIT, Money.ofMinor(minor, Asset.NGN)))));
  }

  private BigInteger posted(UUID accountId) {
    return jdbc.queryForObject(
            "SELECT posted_minor FROM ledger_balance WHERE account_id = ?",
            BigDecimal.class,
            accountId)
        .toBigInteger();
  }

  @Test
  void reversalCompensatesTheOriginalAndLinksBothWays() {
    UUID cash = open(Direction.DEBIT);
    UUID deposit = open(Direction.CREDIT);
    UUID original = post(cash, deposit, 5_000);

    UUID reversal =
        ledger.reverse(new ReverseJournal(key(), original, "operator error", "ops@keel"));

    assertThat(posted(cash)).isEqualTo(BigInteger.ZERO);
    assertThat(posted(deposit)).isEqualTo(BigInteger.ZERO);

    // Linkage: reversal -> original via reverses; original stays queryable forever (FR-2.7.2).
    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT reverses, correlation_id FROM ledger_journal WHERE journal_id = ?", reversal);
    assertThat(row.get("reverses")).isEqualTo(original);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM ledger_journal WHERE journal_id = ?",
                Integer.class,
                original))
        .isEqualTo(1);

    // The reversed event carries actor and is caused by the original posted event (FR-2.7.4).
    Map<String, Object> event =
        jdbc.queryForMap(
            "SELECT causation_id, payload ->> 'actor' AS actor FROM ledger_event"
                + " WHERE type = 'ledger.journal.reversed'"
                + " AND payload ->> 'reversalJournalId' = ?",
            reversal.toString());
    assertThat(event.get("actor")).isEqualTo("ops@keel");
    assertThat(event.get("causation_id"))
        .isEqualTo(
            jdbc.queryForObject(
                "SELECT posted_event_id FROM ledger_journal WHERE journal_id = ?",
                UUID.class,
                original));
  }

  @Test
  void reversalForcePostsBelowTheFloor() {
    // Mistaken credit of 10,000 is largely spent; the reversal still posts, leaving a visible
    // negative balance (receivable) - by design.
    UUID cash = open(Direction.DEBIT);
    UUID deposit = open(Direction.CREDIT);
    UUID spendTarget = open(Direction.CREDIT);
    UUID mistakenCredit = post(cash, deposit, 10_000);
    ledger.post(
        new PostJournal(
            key(),
            "spend",
            null,
            List.of(
                new PostingLine(deposit, Direction.DEBIT, Money.ofMinor(8_000, Asset.NGN)),
                new PostingLine(spendTarget, Direction.CREDIT, Money.ofMinor(8_000, Asset.NGN)))));

    ledger.reverse(new ReverseJournal(key(), mistakenCredit, "mistaken credit", "ops@keel"));
    assertThat(posted(deposit)).isEqualTo(BigInteger.valueOf(-8_000));
  }

  @Test
  void frozenAccountsAcceptReversalsButNotPostings() {
    UUID cash = open(Direction.DEBIT);
    UUID deposit = open(Direction.CREDIT);
    UUID original = post(cash, deposit, 2_000);
    accounts.freeze(new FreezeAccount(key(), deposit, "investigation"));

    assertThatThrownBy(() -> post(cash, deposit, 100))
        .matches(t -> codeOf(t) == LedgerErrorCode.ACCOUNT_FROZEN);
    ledger.reverse(new ReverseJournal(key(), original, "unwind during freeze", "ops@keel"));
    assertThat(posted(deposit)).isEqualTo(BigInteger.ZERO);
  }

  @Test
  void secondReversalAndUnknownJournalAreRejected() {
    UUID cash = open(Direction.DEBIT);
    UUID deposit = open(Direction.CREDIT);
    UUID original = post(cash, deposit, 1_000);

    ledger.reverse(new ReverseJournal(key(), original, "first", "ops@keel"));
    assertThatThrownBy(() -> ledger.reverse(new ReverseJournal(key(), original, "second", "ops")))
        .matches(t -> codeOf(t) == LedgerErrorCode.ALREADY_REVERSED);
    assertThatThrownBy(
            () -> ledger.reverse(new ReverseJournal(key(), UUID.randomUUID(), "ghost", "ops")))
        .matches(t -> codeOf(t) == LedgerErrorCode.JOURNAL_NOT_FOUND);
  }

  @Test
  void reversalReplayReturnsTheSameReversal() {
    UUID cash = open(Direction.DEBIT);
    UUID deposit = open(Direction.CREDIT);
    UUID original = post(cash, deposit, 1_000);
    ReverseJournal command = new ReverseJournal(key(), original, "dup", "ops@keel");
    UUID first = ledger.reverse(command);
    UUID replay = ledger.reverse(command);
    assertThat(replay).isEqualTo(first);
    // Reversed exactly once.
    assertThat(posted(deposit)).isEqualTo(BigInteger.ZERO);
  }
}
