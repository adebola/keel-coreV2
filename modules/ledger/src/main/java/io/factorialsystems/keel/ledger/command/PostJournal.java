package io.factorialsystems.keel.ledger.command;

import io.factorialsystems.keel.ledger.PostingLine;
import java.util.List;

/** Command to post a balanced journal (>= 2 postings, balanced per asset). */
public record PostJournal(String idempotencyKey, String description, List<PostingLine> postings) {}
