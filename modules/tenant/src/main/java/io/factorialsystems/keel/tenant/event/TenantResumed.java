package io.factorialsystems.keel.tenant.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.util.UUID;

/** Emitted when a suspended tenant is resumed (SUSPENDED -> ACTIVE). */
public record TenantResumed(UUID tenantId) implements DomainEvent {
  public static final String TYPE = "tenant.resumed";
  public static final int VERSION = 1;
}
