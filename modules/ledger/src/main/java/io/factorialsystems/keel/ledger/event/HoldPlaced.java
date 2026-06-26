package io.factorialsystems.keel.ledger.event;

import io.factorialsystems.keel.events.DomainEvent;
import io.factorialsystems.keel.money.Money;
import java.util.UUID;

public record HoldPlaced(UUID holdId, UUID accountId, Money amount) implements DomainEvent {
  public static final String TYPE = "ledger.hold.placed";
  public static final int VERSION = 1;
}
