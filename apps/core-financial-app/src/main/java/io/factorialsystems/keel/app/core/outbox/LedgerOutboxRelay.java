package io.factorialsystems.keel.app.core.outbox;

import io.factorialsystems.keel.app.core.tenancy.TenantSchemaIterator;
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
 * Data-plane transactional-outbox relay (plumbing, ADR-0001): every tick, walks each ACTIVE tenant
 * schema (TenantContext pinned per tenant so the routed template lands in that schema's {@code
 * outbox}), publishes unsent rows to Redpanda keyed by tenant id (per-tenant ordering), and marks
 * each row sent only after the broker acknowledges - at-least-once; consumers dedupe on {@code
 * eventId} (FR-2.4.2). A publish failure stops that tenant's batch only (continue-and-collect).
 * Bare JdbcTemplate is plumbing-legal (ADR-0012). Active only under the {@code relay} profile.
 */
@Component
@Profile("relay")
public class LedgerOutboxRelay {

  private static final Logger log = LoggerFactory.getLogger(LedgerOutboxRelay.class);
  private static final int BATCH = 100;

  private final TenantSchemaIterator tenants;
  private final JdbcTemplate routedJdbc;
  private final KafkaTemplate<String, String> kafka;

  LedgerOutboxRelay(
      TenantSchemaIterator tenants, JdbcTemplate routedJdbc, KafkaTemplate<String, String> kafka) {
    this.tenants = tenants;
    this.routedJdbc = routedJdbc;
    this.kafka = kafka;
  }

  @Scheduled(fixedDelayString = "${keel.outbox.relay.interval-ms:2000}")
  public void relayAllTenants() {
    tenants.forEachActiveTenant((tenantId, schema) -> relayOne(tenantId));
  }

  /** Relays one tenant's unsent rows; TenantContext is already pinned by the iterator. */
  private void relayOne(String tenantId) {
    List<Map<String, Object>> rows =
        routedJdbc.queryForList(
            "SELECT id, topic, payload_json FROM outbox WHERE sent_at IS NULL"
                + " ORDER BY created_at LIMIT "
                + BATCH);
    for (Map<String, Object> row : rows) {
      UUID id = (UUID) row.get("id");
      String topic = (String) row.get("topic");
      String payload = String.valueOf(row.get("payload_json"));
      try {
        // Block until the broker acks, then mark sent - never mark a row we failed to publish.
        kafka.send(topic, tenantId, payload).get();
        routedJdbc.update("UPDATE outbox SET sent_at = now() WHERE id = ?", id);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        log.warn("relay interrupted; {} will be retried next tick", id);
        return;
      } catch (Exception e) {
        // Stop this tenant's batch to preserve ordering; rows are retried on the next tick.
        log.error("relay failed for outbox row {} - retrying next tick: {}", id, e.getMessage());
        return;
      }
    }
  }
}
