package io.factorialsystems.keel.events;

import java.time.Instant;
import java.util.UUID;

/**
 * Standard wrapper around every domain event. Carries the metadata that makes the log auditable and
 * the platform multi-tenant. All times are UTC. ADR-0005.
 */
public record EventEnvelope<T extends DomainEvent>(
    UUID eventId,
    String tenantId,
    String type,
    int version,
    Instant occurredAt,
    UUID correlationId,
    UUID causationId,
    long sequence,
    T payload) {}
