package io.factorialsystems.keel.app.tenantadmin.projection;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Folds ledger account lifecycle events off {@code keel.data.ledger} into the control plane's
 * per-tenant {@code catalog.tenant_ledger_account} projection, so the tenant detail view can show
 * an open-account count without ever reading the data plane's ledger schema (CLAUDE.md §5/§9).
 *
 * <p>Envelopes are parsed as raw JSON ({@link JsonNode}) - the consumer deliberately does NOT
 * depend on {@code modules/ledger} event classes, keeping the control plane decoupled from the data
 * plane and the ArchUnit DAG intact. The upsert keyed on (tenant_id, account_id) is idempotent, so
 * at-least-once redelivery cannot double count and auto-commit offsets are safe. Active only under
 * the {@code projection} profile.
 */
@Component
@Profile("projection")
class LedgerAccountProjector {

  private static final Logger log = LoggerFactory.getLogger(LedgerAccountProjector.class);

  private static final String OPENED = "ledger.account.opened";
  private static final String CLOSED = "ledger.account.closed";

  private static final String UPSERT =
      """
      INSERT INTO catalog.tenant_ledger_account (tenant_id, account_id, closed, updated_at)
      VALUES (?::uuid, ?::uuid, ?, now())
      ON CONFLICT (tenant_id, account_id)
      DO UPDATE SET closed = EXCLUDED.closed, updated_at = now()
      """;

  private final JdbcTemplate jdbc;
  private final ObjectMapper json;

  LedgerAccountProjector(JdbcTemplate jdbc, ObjectMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  @KafkaListener(topics = "keel.data.ledger", containerFactory = "ledgerProjectionListenerFactory")
  void onLedgerEvent(String message) {
    JsonNode envelope;
    try {
      envelope = json.readTree(message);
    } catch (RuntimeException e) {
      log.warn("skipping unparseable ledger event: {}", e.getMessage());
      return;
    }

    String type = text(envelope, "type");
    boolean closed;
    if (OPENED.equals(type)) {
      closed = false;
    } else if (CLOSED.equals(type)) {
      closed = true;
    } else {
      return; // only account open/close affect the count; ignore journals, holds, freezes, ...
    }

    String tenantId = text(envelope, "tenantId");
    JsonNode payload = envelope.get("payload");
    String accountId = payload == null ? null : text(payload, "accountId");
    if (tenantId == null || accountId == null) {
      log.warn("account event {} missing tenantId/accountId; skipping", type);
      return;
    }

    jdbc.update(UPSERT, tenantId, accountId, closed);
  }

  private static String text(JsonNode node, String field) {
    JsonNode value = node.get(field);
    return value == null || value.isNull() ? null : value.asText();
  }
}
