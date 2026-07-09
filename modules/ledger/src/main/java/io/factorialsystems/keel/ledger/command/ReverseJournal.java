package io.factorialsystems.keel.ledger.command;

import java.util.UUID;

/**
 * Reverse a posted journal (FR-2.7). {@code actor} is the acting identity recorded on the reversal
 * event (FR-2.7.4) - the API layer takes it from the verified token, never from the request body.
 */
public record ReverseJournal(String idempotencyKey, UUID journalId, String reason, String actor) {}
