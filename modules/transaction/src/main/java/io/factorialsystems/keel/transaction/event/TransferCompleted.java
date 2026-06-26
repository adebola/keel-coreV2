package io.factorialsystems.keel.transaction.event;

import io.factorialsystems.keel.events.DomainEvent;
import io.factorialsystems.keel.money.Money;
import java.util.UUID;

public record TransferCompleted(UUID transferId, UUID journalId, Money amount)
    implements DomainEvent {
  public static final String TYPE = "transaction.completed";
  public static final int VERSION = 1;
}
