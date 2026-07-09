package io.factorialsystems.keel.ledger.internal;

import io.factorialsystems.keel.events.DomainEvent;
import io.factorialsystems.keel.events.EventEnvelope;
import io.factorialsystems.keel.events.EventPublisher;
import io.factorialsystems.keel.events.outbox.OutboxRecord;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerOutboxMapper;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Transactional-outbox {@link EventPublisher} for the data plane: serialises the envelope and
 * appends an {@code outbox} row in the caller's transaction (no dual-write; ADR-0001). The relay
 * publishes to Redpanda; consumers dedupe on {@code eventId}. All ledger events land on one topic,
 * keyed by tenant at the relay.
 */
@Component
class LedgerOutboxEventPublisher implements EventPublisher {
  static final String TOPIC = "keel.data.ledger";

  private final LedgerOutboxMapper outbox;
  private final ObjectMapper json;

  LedgerOutboxEventPublisher(LedgerOutboxMapper outbox, ObjectMapper json) {
    this.outbox = outbox;
    this.json = json;
  }

  @Override
  public void publish(EventEnvelope<? extends DomainEvent> event) {
    String payload;
    try {
      payload = json.writeValueAsString(event);
    } catch (JacksonException e) {
      throw new IllegalStateException("failed to serialise event " + event.type(), e);
    }
    outbox.insert(
        new OutboxRecord(
            UUID.randomUUID(), event.eventId(), TOPIC, payload, event.occurredAt(), null));
  }
}
