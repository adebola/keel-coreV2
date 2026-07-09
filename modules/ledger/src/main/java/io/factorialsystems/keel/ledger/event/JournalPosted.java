package io.factorialsystems.keel.ledger.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.util.List;
import java.util.UUID;

/** Emitted when a balanced journal is durably posted (FR-2.3.3). */
public record JournalPosted(
    UUID journalId, UUID correlationId, String description, List<PostingLeg> legs)
    implements DomainEvent {
  public static final String TYPE = "ledger.journal.posted";
  public static final int VERSION = 1;
}
