package io.factorialsystems.keel.tenant.event;

import io.factorialsystems.keel.events.DomainEvent;
import java.util.UUID;

public record TenantCreated(UUID tenantId, String name, String schemaName) implements DomainEvent {
  public static final String TYPE = "tenant.created";
  public static final int VERSION = 1;
}
