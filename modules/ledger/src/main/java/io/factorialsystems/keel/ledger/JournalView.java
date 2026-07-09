package io.factorialsystems.keel.ledger;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A posted journal with its reversal linkage (FR-2.7.2): {@code reverses} points at the journal
 * this one compensates; {@code reversedBy} at the journal that compensated this one. Either may be
 * null.
 */
public record JournalView(
    UUID journalId,
    UUID correlationId,
    UUID reverses,
    UUID reversedBy,
    String description,
    Instant postedAt,
    List<PostingView> postings) {}
