package io.factorialsystems.keel.transaction.command;

import io.factorialsystems.keel.money.Money;
import java.util.UUID;

public record Transfer(String idempotencyKey, UUID fromAccountId, UUID toAccountId, Money amount) {}
