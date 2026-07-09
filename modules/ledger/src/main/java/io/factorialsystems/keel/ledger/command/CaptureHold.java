package io.factorialsystems.keel.ledger.command;

import java.util.UUID;

/**
 * Capture a placed hold into a posted journal (FR-2.6.3). v1 captures the full hold amount into a
 * two-leg journal: the held account moves in the direction that decreases it, {@code
 * counterpartyAccountId} takes the opposite leg. Partial capture is deferred (SME review).
 */
public record CaptureHold(
    String idempotencyKey, UUID holdId, UUID counterpartyAccountId, String description) {}
