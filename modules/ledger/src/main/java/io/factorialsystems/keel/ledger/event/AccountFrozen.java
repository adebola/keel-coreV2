package io.factorialsystems.keel.ledger.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.util.UUID;

/** Emitted on OPEN -> FROZEN (FR-2.1.3). */
public record AccountFrozen(UUID accountId, String reason) implements DomainEvent {
  public static final String TYPE = "ledger.account.frozen";
  public static final int VERSION = 1;
}
