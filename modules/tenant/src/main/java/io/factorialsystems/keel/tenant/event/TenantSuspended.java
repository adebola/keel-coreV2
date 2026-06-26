package io.factorialsystems.keel.tenant.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.util.UUID;

public record TenantSuspended(UUID tenantId, String reason) implements DomainEvent {
  public static final String TYPE = "tenant.suspended";
  public static final int VERSION = 1;
}
