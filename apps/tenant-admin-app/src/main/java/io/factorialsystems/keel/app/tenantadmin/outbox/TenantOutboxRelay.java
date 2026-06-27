package io.factorialsystems.keel.app.tenantadmin.outbox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Transactional-outbox relay (plumbing, ADR-0001): polls unsent {@code catalog.outbox} rows and
 * publishes each to Redpanda, keyed by tenant id so a tenant's events stay ordered, then marks the
 * row sent. A row is marked sent only after the broker acknowledges, so delivery is at-least-once;
 * consumers dedupe on {@code eventId} (FR-1.3.3). On a publish failure the batch stops and the row
 * is retried on the next tick. Bare {@code JdbcTemplate} is allowed here because this is plumbing,
 * not domain access (ADR-0012). Active only under the {@code relay} profile.
 */
@Component
@Profile("relay")
class TenantOutboxRelay {

  private static final Logger log = LoggerFactory.getLogger(TenantOutboxRelay.class);
  private static final int BATCH = 100;

  private final JdbcTemplate jdbc;
  private final KafkaTemplate<String, String> kafka;
  private final ObjectMapper json;

  TenantOutboxRelay(JdbcTemplate jdbc, KafkaTemplate<String, String> kafka, ObjectMapper json) {
    this.jdbc = jdbc;
    this.kafka = kafka;
    this.json = json;
  }

  @Scheduled(fixedDelayString = "${keel.outbox.relay.interval-ms:2000}")
  void relayPending() {
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT id, topic, payload_json FROM outbox WHERE sent_at IS NULL"
                + " ORDER BY created_at LIMIT "
                + BATCH);

    for (Map<String, Object> row : rows) {
      UUID id = (UUID) row.get("id");
      String topic = (String) row.get("topic");
      String payload = String.valueOf(row.get("payload_json"));
      try {
        // Block until the broker acks, then mark sent — never mark a row we failed to publish.
        kafka.send(topic, tenantKey(payload), payload).get();
        jdbc.update("UPDATE outbox SET sent_at = now() WHERE id = ?", id);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        log.warn("relay interrupted; {} will be retried next tick", id);
        return;
      } catch (Exception e) {
        // Stop the batch to preserve ordering; the unsent rows are retried on the next tick.
        log.error("relay failed for outbox row {} - retrying next tick: {}", id, e.getMessage());
        return;
      }
    }
  }

  /** Partition key = the envelope's tenant id (per-tenant ordering); null if absent. */
  private String tenantKey(String payload) {
    try {
      JsonNode tenantId = json.readTree(payload).get("tenantId");
      return tenantId == null || tenantId.isNull() ? null : tenantId.asText();
    } catch (Exception e) {
      log.warn("outbox payload has no parseable tenantId; publishing with null key");
      return null;
    }
  }
}
