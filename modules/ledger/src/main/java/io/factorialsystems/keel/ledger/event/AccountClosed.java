package io.factorialsystems.keel.ledger.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.util.UUID;

/** Emitted on close (FR-2.1.4); only reachable at zero balance. */
public record AccountClosed(UUID accountId, String reason) implements DomainEvent {
  public static final String TYPE = "ledger.account.closed";
  public static final int VERSION = 1;
}
