package io.factorialsystems.keel.ledger.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.math.BigInteger;
import java.util.UUID;

/**
 * Emitted when a placed hold is captured into a posted journal (FR-2.6.3). The capture journal's
 * own {@code ledger.journal.posted} event is this event's causation.
 */
public record HoldCaptured(
    UUID holdId, UUID accountId, BigInteger amountMinor, String assetCode, UUID captureJournalId)
    implements DomainEvent {
  public static final String TYPE = "ledger.hold.captured";
  public static final int VERSION = 1;
}
