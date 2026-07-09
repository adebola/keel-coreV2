package io.factorialsystems.keel.app.core.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import io.factorialsystems.keel.app.core.AbstractLedgerIT;
import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.LedgerAccountService;
import io.factorialsystems.keel.ledger.LedgerErrorCode;
import io.factorialsystems.keel.ledger.LedgerException;
import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.ledger.command.OpenAccount;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.Money;
import io.factorialsystems.keel.security.TenantContext;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * FR-2.8.3: pessimistic locking serialises racing writers. Worker threads pin their own
 * TenantContext (ThreadLocal) before touching the ledger.
 */
class LedgerPostingConcurrencyIT extends AbstractLedgerIT {

  @Autowired LedgerService ledger;
  @Autowired LedgerAccountService accounts;
  @Autowired JdbcTemplate jdbc;

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private UUID open(Direction side) {
    return accounts.open(
        new OpenAccount(key(), "DN-" + UUID.randomUUID(), "test", "NGN", side, null));
  }

  private <T> T inTenantThread(CyclicBarrier barrier, Callable<T> body) throws Exception {
    TenantContext.set(TENANT_ID, SCHEMA);
    try {
      barrier.await();
      return body.call();
    } finally {
      TenantContext.clear();
    }
  }

  @Test
  void racingOverdraftsAdmitExactlyOneWinner() throws Exception {
    UUID cash = open(Direction.DEBIT);
    UUID deposit = open(Direction.CREDIT);
    ledger.post(
        new PostJournal(
            key(),
            "fund",
            null,
            List.of(
                new PostingLine(cash, Direction.DEBIT, Money.ofMinor(1_000, Asset.NGN)),
                new PostingLine(deposit, Direction.CREDIT, Money.ofMinor(1_000, Asset.NGN)))));

    // Two debits of 800 each individually fit the balance of 1000; together they overdraw.
    CyclicBarrier barrier = new CyclicBarrier(2);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      List<Future<Object>> results =
          pool.invokeAll(
              List.of(
                  () ->
                      inTenantThread(
                          barrier,
                          () ->
                              ledger.post(
                                  new PostJournal(
                                      key(),
                                      "debit-a",
                                      null,
                                      List.of(
                                          new PostingLine(
                                              deposit,
                                              Direction.DEBIT,
                                              Money.ofMinor(800, Asset.NGN)),
                                          new PostingLine(
                                              cash,
                                              Direction.CREDIT,
                                              Money.ofMinor(800, Asset.NGN)))))),
                  () ->
                      inTenantThread(
                          barrier,
                          () ->
                              ledger.post(
                                  new PostJournal(
                                      key(),
                                      "debit-b",
                                      null,
                                      List.of(
                                          new PostingLine(
                                              deposit,
                                              Direction.DEBIT,
                                              Money.ofMinor(800, Asset.NGN)),
                                          new PostingLine(
                                              cash,
                                              Direction.CREDIT,
                                              Money.ofMinor(800, Asset.NGN))))))));

      int wins = 0;
      int cleanRejections = 0;
      for (Future<Object> f : results) {
        try {
          f.get();
          wins++;
        } catch (java.util.concurrent.ExecutionException e) {
          assertThat(e.getCause()).isInstanceOf(LedgerException.class);
          assertThat(((LedgerException) e.getCause()).code())
              .isEqualTo(LedgerErrorCode.OVERDRAFT_NOT_PERMITTED);
          cleanRejections++;
        }
      }
      assertThat(wins).isEqualTo(1);
      assertThat(cleanRejections).isEqualTo(1);
    } finally {
      pool.shutdownNow();
    }

    // The winner left a consistent state: balance 200, fold agrees.
    BigInteger posted =
        jdbc.queryForObject(
                "SELECT posted_minor FROM ledger_balance WHERE account_id = ?",
                BigDecimal.class,
                deposit)
            .toBigInteger();
    assertThat(posted).isEqualTo(BigInteger.valueOf(200));
  }

  @Test
  void racingSameIdempotencyKeyPostsOnceAndBothSeeTheSameJournal() throws Exception {
    UUID cash = open(Direction.DEBIT);
    UUID deposit = open(Direction.CREDIT);
    PostJournal command =
        new PostJournal(
            key(),
            "same-key",
            null,
            List.of(
                new PostingLine(cash, Direction.DEBIT, Money.ofMinor(500, Asset.NGN)),
                new PostingLine(deposit, Direction.CREDIT, Money.ofMinor(500, Asset.NGN))));

    CyclicBarrier barrier = new CyclicBarrier(2);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      List<Future<UUID>> results =
          pool.invokeAll(
              List.of(
                  () -> inTenantThread(barrier, () -> ledger.post(command)),
                  () -> inTenantThread(barrier, () -> ledger.post(command))));
      UUID first = results.get(0).get();
      UUID second = results.get(1).get();
      assertThat(first).isEqualTo(second);
    } finally {
      pool.shutdownNow();
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM ledger_posting WHERE account_id = ?", Integer.class, deposit))
        .isEqualTo(1);
  }
}
