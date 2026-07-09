package io.factorialsystems.keel.ledger.command;

import io.factorialsystems.keel.ledger.PostingLine;
import java.util.List;
import java.util.UUID;

/**
 * Command to post a balanced journal (>= 2 postings, balanced per asset, single asset per journal -
 * FR-2.2). {@code correlationId} groups related journals (e.g. the two legs of an FX conversion,
 * FR-2.2.6); null defaults to the new journal's own id.
 */
public record PostJournal(
    String idempotencyKey, String description, UUID correlationId, List<PostingLine> postings) {}
