package io.factorialsystems.keel.events.outbox;

import java.time.Instant;
import java.util.UUID;

/** A row in the transactional outbox. Relayed to Redpanda, then marked sent. ADR-0001. */
public record OutboxRecord(
    UUID id, UUID eventId, String topic, String payloadJson, Instant createdAt, Instant sentAt) {}
