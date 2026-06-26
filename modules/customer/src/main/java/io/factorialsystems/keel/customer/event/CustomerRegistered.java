package io.factorialsystems.keel.customer.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.util.UUID;

public record CustomerRegistered(UUID customerId, String firstName, String lastName)
    implements DomainEvent {
  public static final String TYPE = "customer.registered";
  public static final int VERSION = 1;
}
