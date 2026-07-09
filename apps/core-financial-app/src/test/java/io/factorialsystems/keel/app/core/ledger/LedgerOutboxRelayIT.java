package io.factorialsystems.keel.app.core.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import io.factorialsystems.keel.app.core.AbstractLedgerIT;
import io.factorialsystems.keel.app.core.outbox.LedgerOutboxRelay;
import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.LedgerAccountService;
import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.ledger.command.OpenAccount;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.Money;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.ConfluentKafkaContainer;

/**
 * The data-plane relay walks every ACTIVE tenant schema, publishes unsent outbox rows to Redpanda
 * keyed by tenant id, and marks them sent only after broker ack (FR-2.4.2). The catalog registry
 * here is a minimal fixture - the control plane owns the real one.
 */
@ActiveProfiles("relay")
class LedgerOutboxRelayIT extends AbstractLedgerIT {

  private static final String TOPIC = "keel.data.ledger";

  static final ConfluentKafkaContainer KAFKA =
      new ConfluentKafkaContainer("confluentinc/cp-kafka:7.6.1");

  static {
    KAFKA.start();
    // Minimal catalog registry so TenantSchemaIterator finds the IT tenant.
    try (Connection c =
            DriverManager.getConnection(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
        Statement st = c.createStatement()) {
      st.execute("CREATE SCHEMA IF NOT EXISTS catalog");
      st.execute(
          "CREATE TABLE IF NOT EXISTS catalog.tenant (tenant_id UUID PRIMARY KEY,"
              + " schema_name TEXT NOT NULL, state TEXT NOT NULL,"
              + " created_at TIMESTAMPTZ NOT NULL DEFAULT now())");
      st.execute(
          "INSERT INTO catalog.tenant (tenant_id, schema_name, state) VALUES"
              + " ('00000000-0000-0000-0000-000000000001', '"
              + SCHEMA
              + "', 'ACTIVE') ON CONFLICT (tenant_id) DO NOTHING");
    } catch (Exception e) {
      throw new IllegalStateException("catalog fixture failed", e);
    }
  }

  @DynamicPropertySource
  static void kafkaProps(DynamicPropertyRegistry registry) {
    registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    // Keep the scheduled tick out of the way; the test drives relayAllTenants() directly.
    registry.add("keel.outbox.relay.interval-ms", () -> 3_600_000);
  }

  @Autowired LedgerOutboxRelay relay;
  @Autowired LedgerService ledger;
  @Autowired LedgerAccountService accounts;
  @Autowired JdbcTemplate jdbc;

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private int unsentCount() {
    return jdbc.queryForObject("SELECT COUNT(*) FROM outbox WHERE sent_at IS NULL", Integer.class);
  }

  @Test
  void relaysCommittedEventsToRedpandaAndMarksThemSent() {
    UUID cash =
        accounts.open(
            new OpenAccount(key(), "DN-" + UUID.randomUUID(), "t", "NGN", Direction.DEBIT, null));
    UUID deposit =
        accounts.open(
            new OpenAccount(key(), "DN-" + UUID.randomUUID(), "t", "NGN", Direction.CREDIT, null));
    ledger.post(
        new PostJournal(
            key(),
            "fund",
            null,
            List.of(
                new PostingLine(cash, Direction.DEBIT, Money.ofMinor(1_000, Asset.NGN)),
                new PostingLine(deposit, Direction.CREDIT, Money.ofMinor(1_000, Asset.NGN)))));

    int unsentBefore =
        jdbc.queryForObject("SELECT COUNT(*) FROM outbox WHERE sent_at IS NULL", Integer.class);
    assertThat(unsentBefore).isGreaterThanOrEqualTo(3); // 2x account.opened + journal.posted

    // Tick until drained: the whole IT suite shares this schema, so the backlog can exceed one
    // relay batch (100) - exactly like production catching up. The iterator clears TenantContext
    // on its way out (it ran on this thread), so re-pin before each assert.
    for (int tick = 0; tick < 20 && unsentCount() > 0; tick++) {
      relay.relayAllTenants();
      io.factorialsystems.keel.security.TenantContext.set(TENANT_ID, SCHEMA);
    }
    assertThat(unsentCount()).isZero();

    // The events actually arrived, keyed by tenant id, envelope intact.
    List<ConsumerRecord<String, String>> records = consumeAll();
    assertThat(records).hasSizeGreaterThanOrEqualTo(3);
    assertThat(records)
        .allSatisfy(
            r -> {
              assertThat(r.key()).isEqualTo("00000000-0000-0000-0000-000000000001");
              assertThat(r.value()).contains("\"eventId\"");
            });
    assertThat(records.stream().map(ConsumerRecord::value))
        .anyMatch(v -> v.contains("ledger.journal.posted"));

    // Re-running the relay resends nothing (sent_at gate).
    relay.relayAllTenants();
    io.factorialsystems.keel.security.TenantContext.set(TENANT_ID, SCHEMA);
    assertThat(consumeAll()).isEmpty();
  }

  private List<ConsumerRecord<String, String>> consumeAll() {
    Properties props = new Properties();
    props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
    props.put(ConsumerConfig.GROUP_ID_CONFIG, "it-relay");
    props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "true");
    props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    List<ConsumerRecord<String, String>> out = new ArrayList<>();
    try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
      consumer.subscribe(List.of(TOPIC));
      // Drain fully: stop only after two consecutive empty polls (or the deadline), so committed
      // offsets cover everything published so far - the "resends nothing" check depends on it.
      long deadline = System.currentTimeMillis() + 15_000;
      int emptyPolls = 0;
      while (System.currentTimeMillis() < deadline && emptyPolls < 2) {
        var batch = consumer.poll(Duration.ofMillis(500));
        if (batch.isEmpty()) {
          emptyPolls = out.isEmpty() ? 0 : emptyPolls + 1;
        } else {
          emptyPolls = 0;
          batch.forEach(out::add);
        }
      }
    }
    return out;
  }
}
