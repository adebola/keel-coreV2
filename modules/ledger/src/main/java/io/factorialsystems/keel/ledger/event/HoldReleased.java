package io.factorialsystems.keel.ledger.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.math.BigInteger;
import java.util.UUID;

/** Emitted when a placed hold is released, restoring available balance (FR-2.6.2). */
public record HoldReleased(
    UUID holdId, UUID accountId, BigInteger amountMinor, String assetCode, String reason)
    implements DomainEvent {
  public static final String TYPE = "ledger.hold.released";
  public static final int VERSION = 1;
}
