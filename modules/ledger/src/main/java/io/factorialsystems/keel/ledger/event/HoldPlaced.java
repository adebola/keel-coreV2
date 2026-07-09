package io.factorialsystems.keel.ledger.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.math.BigInteger;
import java.util.UUID;

/** Emitted when a hold reduces available balance (FR-2.6.1). */
public record HoldPlaced(
    UUID holdId,
    UUID accountId,
    BigInteger amountMinor,
    String assetCode,
    String reason,
    UUID correlationId)
    implements DomainEvent {
  public static final String TYPE = "ledger.hold.placed";
  public static final int VERSION = 1;
}
