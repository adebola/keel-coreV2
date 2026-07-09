package io.factorialsystems.keel.app.core.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.factorialsystems.keel.app.core.AbstractLedgerIT;
import io.factorialsystems.keel.events.DomainEvent;
import io.factorialsystems.keel.events.EventEnvelope;
import io.factorialsystems.keel.events.EventPublisher;
import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.LedgerAccountService;
import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.ledger.command.OpenAccount;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.Money;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Atomicity proof without killing the JVM (FR-2.3.4 / NFR-2.2): the outbox publisher is the LAST
 * write in the posting transaction - if it explodes, nothing else survives: no journal, no
 * postings, no event, no idempotency row, no balance movement.
 */
@SpringBootTest(
    classes = {
      io.factorialsystems.keel.app.core.CoreFinancialApplication.class,
      AbstractLedgerIT.StubTenantRegistry.class,
      LedgerPostingRollbackIT.ExplodingPublisherConfig.class
    })
class LedgerPostingRollbackIT extends AbstractLedgerIT {

  static final AtomicBoolean EXPLODE = new AtomicBoolean(false);

  @TestConfiguration
  public static class ExplodingPublisherConfig {
    @Bean
    @Primary
    EventPublisher explodingPublisher(
        io.factorialsystems.keel.ledger.internal.persistence.LedgerOutboxMapper outbox,
        tools.jackson.databind.ObjectMapper json) {
      return new EventPublisher() {
        @Override
        public void publish(EventEnvelope<? extends DomainEvent> event) {
          if (EXPLODE.get()) {
            throw new IllegalStateException("publisher exploded after balance update");
          }
          outbox.insert(
              new io.factorialsystems.keel.events.outbox.OutboxRecord(
                  UUID.randomUUID(),
                  event.eventId(),
                  "keel.data.ledger",
                  json.writeValueAsString(event),
                  event.occurredAt(),
                  null));
        }
      };
    }
  }

  @Autowired LedgerService ledger;
  @Autowired LedgerAccountService accounts;
  @Autowired JdbcTemplate jdbc;

  @AfterEach
  void disarm() {
    EXPLODE.set(false);
  }

  private static String key() {
    return UUID.randomUUID().toString();
  }

  @Test
  void aFailureAfterTheBalanceUpdateRollsBackEverything() {
    UUID cash =
        accounts.open(
            new OpenAccount(key(), "DN-" + UUID.randomUUID(), "t", "NGN", Direction.DEBIT, null));
    UUID deposit =
        accounts.open(
            new OpenAccount(key(), "DN-" + UUID.randomUUID(), "t", "NGN", Direction.CREDIT, null));

    long journalsBefore = count("ledger_journal");
    long postingsBefore = count("ledger_posting");
    long eventsBefore = count("ledger_event");
    long keysBefore = count("idempotency_keys");

    EXPLODE.set(true);
    String idempotencyKey = key();
    assertThatThrownBy(
            () ->
                ledger.post(
                    new PostJournal(
                        idempotencyKey,
                        "doomed",
                        null,
                        List.of(
                            new PostingLine(cash, Direction.DEBIT, Money.ofMinor(700, Asset.NGN)),
                            new PostingLine(
                                deposit, Direction.CREDIT, Money.ofMinor(700, Asset.NGN))))))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("exploded");
    EXPLODE.set(false);

    // Single-transaction atomicity: NOTHING persisted.
    assertThat(count("ledger_journal")).isEqualTo(journalsBefore);
    assertThat(count("ledger_posting")).isEqualTo(postingsBefore);
    assertThat(count("ledger_event")).isEqualTo(eventsBefore);
    assertThat(count("idempotency_keys")).isEqualTo(keysBefore);
    assertThat(posted(deposit)).isEqualTo(BigInteger.ZERO);
    assertThat(posted(cash)).isEqualTo(BigInteger.ZERO);

    // And the idempotency key is reusable: the retry posts cleanly (kill-pre-ack semantics).
    UUID journalId =
        ledger.post(
            new PostJournal(
                idempotencyKey,
                "doomed",
                null,
                List.of(
                    new PostingLine(cash, Direction.DEBIT, Money.ofMinor(700, Asset.NGN)),
                    new PostingLine(deposit, Direction.CREDIT, Money.ofMinor(700, Asset.NGN)))));
    assertThat(journalId).isNotNull();
    assertThat(posted(deposit)).isEqualTo(BigInteger.valueOf(700));
  }

  private long count(String table) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
  }

  private BigInteger posted(UUID accountId) {
    return jdbc.queryForObject(
            "SELECT posted_minor FROM ledger_balance WHERE account_id = ?",
            BigDecimal.class,
            accountId)
        .toBigInteger();
  }
}
