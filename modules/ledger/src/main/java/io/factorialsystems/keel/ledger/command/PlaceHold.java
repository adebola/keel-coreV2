package io.factorialsystems.keel.ledger.command;

import io.factorialsystems.keel.money.Money;
import java.util.UUID;

public record PlaceHold(String idempotencyKey, UUID accountId, Money amount) {}
