package io.factorialsystems.keel.tenant;

import java.util.Map;
import java.util.UUID;

/**
 * One authorization/audit event (FR-1.2.6). {@code tenantId} may be null for an event not tied to a
 * specific tenant; {@code detail} carries structured context (e.g. request id, reason) and is
 * stored as JSONB.
 */
public record AuditEntry(
    String actor,
    UUID tenantId,
    String action,
    String outcome,
    String ip,
    Map<String, Object> detail) {}
