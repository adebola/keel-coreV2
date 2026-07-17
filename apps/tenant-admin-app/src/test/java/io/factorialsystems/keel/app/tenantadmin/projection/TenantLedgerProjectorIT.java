package io.factorialsystems.keel.app.tenantadmin.projection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.factorialsystems.keel.app.tenantadmin.AbstractTenantAdminIT;
import java.time.Duration;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.ConfluentKafkaContainer;

/**
 * The projection consumer must fold {@code ledger.account.opened/closed} events off {@code
 * keel.data.ledger} into the per-tenant {@code catalog.tenant_ledger_account} table, idempotently
 * (at-least-once redelivery must not double count). Runs under {@code projection} + {@code
 * stub-realm} against real Postgres + Kafka.
 */
@SpringBootTest
@ActiveProfiles({"projection", "stub-realm"})
class TenantLedgerProjectorIT extends AbstractTenantAdminIT {

  private static final String TOPIC = "keel.data.ledger";

  static final ConfluentKafkaContainer KAFKA =
      new ConfluentKafkaContainer("confluentinc/cp-kafka:7.6.1");

  static {
    KAFKA.start();
  }

  @DynamicPropertySource
  static void kafkaProps(DynamicPropertyRegistry registry) {
    registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
  }

  @TestConfiguration
  static class TestSecurity {
    @Bean
    JwtDecoder jwtDecoder() {
      return token -> {
        throw new UnsupportedOperationException("authentication is not exercised in this test");
      };
    }
  }

  @Autowired JdbcTemplate jdbc;

  private KafkaProducer<String, String> producer() {
    Properties props = new Properties();
    props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
    props.put(ProducerConfig.ACKS_CONFIG, "all");
    return new KafkaProducer<>(props, new StringSerializer(), new StringSerializer());
  }

  private void publish(UUID tenantId, String type, UUID accountId) {
    String envelope =
        "{\"eventId\":\""
            + UUID.randomUUID()
            + "\",\"tenantId\":\""
            + tenantId
            + "\",\"type\":\""
            + type
            + "\",\"version\":1,\"payload\":{\"accountId\":\""
            + accountId
            + "\"}}";
    try (KafkaProducer<String, String> p = producer()) {
      p.send(new ProducerRecord<>(TOPIC, tenantId.toString(), envelope));
      p.flush();
    }
  }

  private long openAccounts(UUID tenantId) {
    Long n =
        jdbc.queryForObject(
            "SELECT count(*) FROM catalog.tenant_ledger_account WHERE tenant_id = ? AND NOT closed",
            Long.class,
            tenantId);
    return n == null ? 0 : n;
  }

  @Test
  void folds_opened_and_closed_events_into_the_open_account_count() {
    UUID tenant = UUID.randomUUID();
    UUID a1 = UUID.randomUUID();
    UUID a2 = UUID.randomUUID();
    UUID a3 = UUID.randomUUID();

    publish(tenant, "ledger.account.opened", a1);
    publish(tenant, "ledger.account.opened", a2);
    publish(tenant, "ledger.account.opened", a3);
    publish(tenant, "ledger.account.closed", a2);

    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(() -> assertThat(openAccounts(tenant)).isEqualTo(2));
  }

  @Test
  void redelivery_of_the_same_event_does_not_double_count() {
    UUID tenant = UUID.randomUUID();
    UUID account = UUID.randomUUID();

    publish(tenant, "ledger.account.opened", account);
    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(() -> assertThat(openAccounts(tenant)).isEqualTo(1));

    // Same account opened again (at-least-once redelivery / duplicate) — still one open account.
    publish(tenant, "ledger.account.opened", account);
    publish(tenant, "ledger.account.opened", account);
    await()
        .during(Duration.ofSeconds(2))
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(() -> assertThat(openAccounts(tenant)).isEqualTo(1));
  }

  @Test
  void non_account_events_are_ignored() {
    UUID tenant = UUID.randomUUID();
    publish(tenant, "ledger.journal.posted", UUID.randomUUID());
    // Give the consumer time; the count must stay zero.
    await()
        .during(Duration.ofSeconds(2))
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(() -> assertThat(openAccounts(tenant)).isZero());
  }
}
