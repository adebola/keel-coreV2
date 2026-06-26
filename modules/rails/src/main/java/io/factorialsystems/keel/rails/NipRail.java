package io.factorialsystems.keel.rails;

import io.factorialsystems.keel.money.Money;
import java.util.UUID;

/** NIBSS NIP adapter - name enquiry and fund transfer. */
public interface NipRail {
  NipResult send(UUID fromAccount, String toNuban, String toBankCode, Money amount, UUID reference);
}
