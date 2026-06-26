package io.factorialsystems.keel.ledger.event;

import io.factorialsystems.keel.events.DomainEvent;
import io.factorialsystems.keel.ledger.PostingLine;
import java.util.List;
import java.util.UUID;

/** Emitted when a balanced journal is durably posted. */
public record JournalPosted(UUID journalId, String description, List<PostingLine> postings)
    implements DomainEvent {
  public static final String TYPE = "ledger.journal.posted";
  public static final int VERSION = 1;
}
