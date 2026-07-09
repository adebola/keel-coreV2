package io.factorialsystems.keel.app.core.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import io.factorialsystems.keel.api.PageResponse;
import io.factorialsystems.keel.app.core.AbstractLedgerIT;
import io.factorialsystems.keel.ledger.BalanceView;
import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.JournalView;
import io.factorialsystems.keel.ledger.LedgerAccountService;
import io.factorialsystems.keel.ledger.LedgerQueryService;
import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.ledger.StatementLine;
import io.factorialsystems.keel.ledger.command.OpenAccount;
import io.factorialsystems.keel.ledger.command.PlaceHold;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.ledger.command.ReverseJournal;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.Money;
import java.math.BigInteger;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class LedgerQueryIT extends AbstractLedgerIT {

  @Autowired LedgerService ledger;
  @Autowired LedgerAccountService accounts;
  @Autowired LedgerQueryService queries;

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private UUID open(Direction side) {
    return accounts.open(
        new OpenAccount(key(), "DN-" + UUID.randomUUID(), "test", "NGN", side, null));
  }

  private UUID post(UUID debit, UUID credit, long minor) {
    return ledger.post(
        new PostJournal(
            key(),
            "mv",
            null,
            List.of(
                new PostingLine(debit, Direction.DEBIT, Money.ofMinor(minor, Asset.NGN)),
                new PostingLine(credit, Direction.CREDIT, Money.ofMinor(minor, Asset.NGN)))));
  }

  @Test
  void balanceViewReportsPostedHeldAndAvailable() {
    UUID cash = open(Direction.DEBIT);
    UUID deposit = open(Direction.CREDIT);
    post(cash, deposit, 10_000);
    ledger.placeHold(new PlaceHold(key(), deposit, Money.ofMinor(3_000, Asset.NGN), "auth", null));

    BalanceView view = queries.balance(deposit);
    assertThat(view.posted().minorUnits()).isEqualTo(BigInteger.valueOf(10_000));
    assertThat(view.held().minorUnits()).isEqualTo(BigInteger.valueOf(3_000));
    assertThat(view.available().minorUnits()).isEqualTo(BigInteger.valueOf(7_000));
  }

  @Test
  void asOfBalanceFoldsOnlyPostingsUpToTheInstant() throws InterruptedException {
    UUID cash = open(Direction.DEBIT);
    UUID deposit = open(Direction.CREDIT);
    post(cash, deposit, 1_000);
    Thread.sleep(50);
    Instant betweenPostings = Instant.now();
    Thread.sleep(50);
    post(cash, deposit, 2_000);

    assertThat(queries.balanceAsOf(deposit, betweenPostings).minorUnits())
        .isEqualTo(BigInteger.valueOf(1_000));
    assertThat(queries.balanceAsOf(deposit, Instant.now()).minorUnits())
        .isEqualTo(BigInteger.valueOf(3_000));
    assertThat(queries.balanceAsOf(deposit, betweenPostings.minusSeconds(3600)).minorUnits())
        .isEqualTo(BigInteger.ZERO);
  }

  @Test
  void statementPaginatesByCursorNewestFirstWithRunningBalance() {
    UUID cash = open(Direction.DEBIT);
    UUID deposit = open(Direction.CREDIT);
    for (int i = 1; i <= 7; i++) {
      post(cash, deposit, i * 100);
    }

    PageResponse<StatementLine> page1 = queries.statement(deposit, null, 3);
    assertThat(page1.items()).hasSize(3);
    assertThat(page1.hasMore()).isTrue();
    assertThat(page1.items().get(0).sequence()).isEqualTo(7); // newest first
    assertThat(page1.items().get(0).balanceAfter().minorUnits())
        .isEqualTo(BigInteger.valueOf(2_800)); // 100+...+700

    List<StatementLine> all = new ArrayList<>(page1.items());
    String cursor = page1.nextCursor();
    while (cursor != null) {
      PageResponse<StatementLine> page = queries.statement(deposit, cursor, 3);
      all.addAll(page.items());
      cursor = page.nextCursor();
    }
    assertThat(all).hasSize(7);
    // Sequences descend 7..1 with no gaps across pages.
    assertThat(all.stream().map(StatementLine::sequence).toList())
        .containsExactly(7L, 6L, 5L, 4L, 3L, 2L, 1L);
  }

  @Test
  void journalViewCarriesPostingsAndReversalLinkage() {
    UUID cash = open(Direction.DEBIT);
    UUID deposit = open(Direction.CREDIT);
    UUID original = post(cash, deposit, 4_000);
    UUID reversal = ledger.reverse(new ReverseJournal(key(), original, "undo", "ops@keel"));

    JournalView originalView = queries.journal(original).orElseThrow();
    assertThat(originalView.postings()).hasSize(2);
    assertThat(originalView.reverses()).isNull();
    assertThat(originalView.reversedBy()).isEqualTo(reversal);

    JournalView reversalView = queries.journal(reversal).orElseThrow();
    assertThat(reversalView.reverses()).isEqualTo(original);
    assertThat(reversalView.correlationId()).isEqualTo(originalView.correlationId());
    assertThat(queries.journal(UUID.randomUUID())).isEmpty();
  }
}
