package io.factorialsystems.keel.ledger.command;

import java.util.UUID;

public record ReverseJournal(String idempotencyKey, UUID journalId, String reason) {}
