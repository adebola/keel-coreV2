package io.factorialsystems.keel.ledger.internal;

import io.factorialsystems.keel.events.DomainEvent;
import io.factorialsystems.keel.events.EventEnvelope;
import io.factorialsystems.keel.events.EventPublisher;
import io.factorialsystems.keel.ledger.internal.persistence.EventRow;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerEventMapper;
import io.factorialsystems.keel.security.TenantContext;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * The single write path into the event store (FR-2.3): serialises the payload, computes the
 * tamper-evidence hash (FR-2.3.5), appends the {@code ledger_event} row, then hands the envelope to
 * the outbox publisher - all inside the caller's transaction (FR-2.3.4).
 *
 * <p>Envelope {@code sequence} is the per-tenant event-store position, a database identity
 * populated by the insert (gaps from rolled-back transactions are legitimate). The gap-free
 * ordering guarantee (FR-2.8.4) belongs to per-account posting sequences, not this. The envelope is
 * therefore only constructible AFTER the insert.
 *
 * <p>The caller supplies {@code eventId} so it can be cross-referenced before the append -
 * ledger_journal.posted_event_id must be written at journal-insert time (append-only table).
 */
@Component
class LedgerEventAppender {

  private final LedgerEventMapper events;
  private final EventPublisher publisher;
  private final ObjectMapper json;

  LedgerEventAppender(LedgerEventMapper events, EventPublisher publisher, ObjectMapper json) {
    this.events = events;
    this.publisher = publisher;
    this.json = json;
  }

  <T extends DomainEvent> EventEnvelope<T> append(
      UUID eventId,
      String type,
      int version,
      Instant occurredAt,
      UUID correlationId,
      UUID causationId,
      T payload) {

    String payloadJson;

    try {
      payloadJson = json.writeValueAsString(payload);
    } catch (JacksonException e) {
      throw new IllegalStateException("failed to serialise payload for " + type, e);
    }

    String hash =
        Hashing.sha256Hex(
            type
                + "|"
                + version
                + "|"
                + occurredAt
                + "|"
                + correlationId
                + "|"
                + causationId
                + "|"
                + payloadJson);

    EventRow row =
        new EventRow(
            eventId, type, version, occurredAt, correlationId, causationId, payloadJson, hash);
    events.insert(row);

    EventEnvelope<T> envelope =
        new EventEnvelope<>(
            eventId,
            TenantContext.tenantId(),
            type,
            version,
            occurredAt,
            correlationId,
            causationId,
            row.getSequence(),
            payload);
    publisher.publish(envelope);

    return envelope;
  }
}
