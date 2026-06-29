package io.factorialsystems.keel.app.tenantadmin.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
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
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * The relay must publish every unsent {@code catalog.outbox} row to Redpanda keyed by tenant id
 * (for per-tenant ordering) and mark it sent, exactly the at-least-once contract the data plane
 * relies on (§7, FR-1.3.x). Runs under the {@code relay} profile against real Postgres + Kafka.
 */
@SpringBootTest
@ActiveProfiles({"relay", "stub-realm"})
@Testcontainers
class TenantOutboxRelayIT {

  private static final String TOPIC = "keel.control.tenant";

  @Container
  static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");

  @Container
  static final KafkaContainer KAFKA =
      new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.1"));

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> PG.getJdbcUrl() + "&currentSchema=catalog");
    registry.add("spring.datasource.username", PG::getUsername);
    registry.add("spring.datasource.password", PG::getPassword);
    registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    // Keep the scheduled tick out of the way; the test drives relayPending() directly.
    registry.add("keel.outbox.relay.interval-ms", () -> 3_600_000);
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

  @Autowired TenantOutboxRelay relay;
  @Autowired JdbcTemplate jdbc;

  private void insertOutboxRow(UUID id, UUID tenantId, String type) {
    String payload =
        "{\"eventId\":\""
            + UUID.randomUUID()
            + "\",\"tenantId\":\""
            + tenantId
            + "\",\"type\":\""
            + type
            + "\"}";
    jdbc.update(
        "INSERT INTO catalog.outbox (id, event_id, topic, payload_json, created_at, sent_at)"
            + " VALUES (?, ?, ?, ?::jsonb, now(), NULL)",
        id,
        UUID.randomUUID(),
        TOPIC,
        payload);
  }

  private ConsumerRecord<String, String> consumeOne() {
    Properties props = new Properties();
    props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
    props.put(ConsumerConfig.GROUP_ID_CONFIG, "relay-it-" + UUID.randomUUID());
    props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
    try (var consumer =
        new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer())) {
      consumer.subscribe(List.of(TOPIC));
      long deadline = System.currentTimeMillis() + 15_000;
      while (System.currentTimeMillis() < deadline) {
        ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
        if (!records.isEmpty()) {
          return records.iterator().next();
        }
      }
      return null;
    }
  }

  @Test
  void relays_pending_row_keyed_by_tenant_and_marks_sent() {
    UUID id = UUID.randomUUID();
    UUID tenantId = UUID.randomUUID();
    insertOutboxRow(id, tenantId, "tenant.created");

    relay.relayPending();

    ConsumerRecord<String, String> record = consumeOne();
    assertThat(record).isNotNull();
    assertThat(record.key()).isEqualTo(tenantId.toString());
    assertThat(record.value()).contains("tenant.created");

    Map<String, Object> row =
        jdbc.queryForMap("SELECT sent_at FROM catalog.outbox WHERE id = ?", id);
    assertThat(row.get("sent_at")).isNotNull();
  }

  @Test
  void already_sent_rows_are_not_reselected() {
    UUID id = UUID.randomUUID();
    insertOutboxRow(id, UUID.randomUUID(), "tenant.suspended");
    jdbc.update("UPDATE catalog.outbox SET sent_at = now() WHERE id = ?", id);

    relay.relayPending(); // must not touch already-sent rows

    Integer unsent =
        jdbc.queryForObject(
            "SELECT count(*) FROM catalog.outbox WHERE id = ? AND sent_at IS NOT NULL",
            Integer.class,
            id);
    assertThat(unsent).isEqualTo(1);
  }
}
