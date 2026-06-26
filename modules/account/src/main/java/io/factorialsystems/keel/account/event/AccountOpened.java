package io.factorialsystems.keel.account.event;

import io.factorialsystems.keel.account.NormalSide;
import io.factorialsystems.keel.events.DomainEvent;
import java.util.UUID;

public record AccountOpened(
    UUID accountId, String assetCode, NormalSide normalSide, String classification)
    implements DomainEvent {
  public static final String TYPE = "account.opened";
  public static final int VERSION = 1;
}
