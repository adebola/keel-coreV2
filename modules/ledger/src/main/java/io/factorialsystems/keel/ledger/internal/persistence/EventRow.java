package io.factorialsystems.keel.ledger.internal.persistence;

import java.time.Instant;
import java.util.UUID;

/**
 * ledger_event insert holder. Mutable by necessity: the store {@code sequence} is a database
 * identity returned through JDBC generated keys into {@link #setSequence}.
 */
public class EventRow {

  private Long sequence;
  private UUID eventId;
  private String type;
  private int version;
  private Instant occurredAt;
  private UUID correlationId;
  private UUID causationId;
  private String payload;
  private String hash;

  public EventRow() {}

  public EventRow(
      UUID eventId,
      String type,
      int version,
      Instant occurredAt,
      UUID correlationId,
      UUID causationId,
      String payload,
      String hash) {
    this.eventId = eventId;
    this.type = type;
    this.version = version;
    this.occurredAt = occurredAt;
    this.correlationId = correlationId;
    this.causationId = causationId;
    this.payload = payload;
    this.hash = hash;
  }

  public Long getSequence() {
    return sequence;
  }

  public void setSequence(Long sequence) {
    this.sequence = sequence;
  }

  public UUID getEventId() {
    return eventId;
  }

  public String getType() {
    return type;
  }

  public int getVersion() {
    return version;
  }

  public Instant getOccurredAt() {
    return occurredAt;
  }

  public UUID getCorrelationId() {
    return correlationId;
  }

  public UUID getCausationId() {
    return causationId;
  }

  public String getPayload() {
    return payload;
  }

  public String getHash() {
    return hash;
  }
}
