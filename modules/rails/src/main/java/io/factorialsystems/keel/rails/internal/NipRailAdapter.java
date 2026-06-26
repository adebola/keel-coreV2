package io.factorialsystems.keel.rails.internal;

import io.factorialsystems.keel.money.Money;
import io.factorialsystems.keel.rails.NipRail;
import io.factorialsystems.keel.rails.NipResult;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class NipRailAdapter implements NipRail {
  @Override
  public NipResult send(
      UUID fromAccount, String toNuban, String toBankCode, Money amount, UUID reference) {
    throw new UnsupportedOperationException("NIP adapter - to be implemented (Phase 1)");
  }
}
