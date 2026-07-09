package io.factorialsystems.keel.ledger.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.util.UUID;

/** Emitted on FROZEN -> OPEN (FR-2.1.3). */
public record AccountUnfrozen(UUID accountId, String reason) implements DomainEvent {
  public static final String TYPE = "ledger.account.unfrozen";
  public static final int VERSION = 1;
}
