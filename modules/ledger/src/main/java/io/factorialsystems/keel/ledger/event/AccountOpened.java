package io.factorialsystems.keel.ledger.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.math.BigInteger;
import java.util.UUID;

/** Emitted when a ledger account is opened (FR-2.1.1). */
public record AccountOpened(
    UUID accountId,
    String displayNumber,
    String classification,
    String assetCode,
    String normalSide,
    BigInteger overdraftFloorMinor)
    implements DomainEvent {
  public static final String TYPE = "ledger.account.opened";
  public static final int VERSION = 1;
}
