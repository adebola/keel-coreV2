package io.factorialsystems.keel.tenant.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.factorialsystems.keel.events.DomainEvent;
import io.factorialsystems.keel.events.EventEnvelope;
import io.factorialsystems.keel.events.EventPublisher;
import io.factorialsystems.keel.events.outbox.OutboxRecord;
import io.factorialsystems.keel.tenant.internal.persistence.OutboxMapper;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Transactional-outbox {@link EventPublisher}: serialises the envelope to JSON and appends an
 * {@code outbox} row in the caller's transaction (no dual-write; ADR-0001). A separate relay
 * publishes to Redpanda. All control-plane events land on one topic; consumers dedupe on {@code
 * eventId}.
 */
@Component
class OutboxEventPublisher implements EventPublisher {
  static final String TOPIC = "keel.control.tenant";

  private final OutboxMapper outbox;
  private final ObjectMapper json;

  OutboxEventPublisher(OutboxMapper outbox, ObjectMapper json) {
    this.outbox = outbox;
    this.json = json;
  }

  @Override
  public void publish(EventEnvelope<? extends DomainEvent> event) {
    String payload;

    try {
      payload = json.writeValueAsString(event);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("failed to serialise event " + event.type(), e);
    }

    outbox.insert(
        new OutboxRecord(
            UUID.randomUUID(), event.eventId(), TOPIC, payload, event.occurredAt(), null));
  }
}
