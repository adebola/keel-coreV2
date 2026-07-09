package io.factorialsystems.keel.ledger.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.util.List;
import java.util.UUID;

/**
 * Emitted when a journal is reversed by a compensating journal (FR-2.7). {@code actor} is the
 * identity that authorised the reversal (FR-2.7.4).
 */
public record JournalReversed(
    UUID reversalJournalId,
    UUID originalJournalId,
    String reason,
    String actor,
    List<PostingLeg> legs)
    implements DomainEvent {
  public static final String TYPE = "ledger.journal.reversed";
  public static final int VERSION = 1;
}
