package io.factorialsystems.keel.tenant.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.util.UUID;

/** Emitted when a tenant is closed (ACTIVE | SUSPENDED -> CLOSED). */
public record TenantClosed(UUID tenantId, String reason) implements DomainEvent {
  public static final String TYPE = "tenant.closed";
  public static final int VERSION = 1;
}
