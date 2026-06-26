package io.factorialsystems.keel.ledger.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.util.UUID;

public record JournalReversed(UUID reversalJournalId, UUID originalJournalId, String reason)
    implements DomainEvent {
  public static final String TYPE = "ledger.journal.reversed";
  public static final int VERSION = 1;
}
