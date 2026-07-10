package io.factorialsystems.keel.ledger.internal.persistence;

import java.time.Instant;
import java.util.UUID;

/**
 * Ledger_journal row. Append-only: postedEventId must be known at insert time (the engine generates
 * the event id before writing the journal).
 */
public record JournalRow(
    UUID journalId,
    UUID correlationId,
    UUID reverses,
    UUID postedEventId,
    String description,
    Instant postedAt,
    String hash) {}
