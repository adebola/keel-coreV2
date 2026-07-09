package io.factorialsystems.keel.ledger.command;

import java.util.UUID;

/** Release a placed hold, e.g. on authorisation expiry (FR-2.6.2). */
public record ReleaseHold(String idempotencyKey, UUID holdId, String reason) {}
