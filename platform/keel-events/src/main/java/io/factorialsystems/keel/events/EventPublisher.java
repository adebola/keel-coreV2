package io.factorialsystems.keel.events;

/** Publishes domain events. Implementations write to the transactional outbox (ADR-0001). */
public interface EventPublisher {
  void publish(EventEnvelope<? extends DomainEvent> event);
}
