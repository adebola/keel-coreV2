package io.factorialsystems.keel.tenant.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.factorialsystems.keel.tenant.AuditEntry;
import io.factorialsystems.keel.tenant.AuditTrail;
import io.factorialsystems.keel.tenant.internal.persistence.AuditLogMapper;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Writes audit entries to {@code catalog.audit_log}; detail is serialised to JSONB. */
@Component
class AuditTrailImpl implements AuditTrail {

  private final AuditLogMapper audit;
  private final ObjectMapper json;

  AuditTrailImpl(AuditLogMapper audit, ObjectMapper json) {
    this.audit = audit;
    this.json = json;
  }

  /**
   * Last-resort sentinel so a missing token claim never breaks the audit insert (actor is NOT
   * NULL).
   */
  private static final String UNKNOWN_ACTOR = "unknown";

  @Override
  public void record(AuditEntry entry) {
    audit.insert(
        UUID.randomUUID(),
        actorOrUnknown(entry.actor()),
        entry.tenantId(),
        entry.action(),
        entry.outcome(),
        entry.ip(),
        detailJson(entry.detail()));
  }

  private static String actorOrUnknown(String actor) {
    return actor == null || actor.isBlank() ? UNKNOWN_ACTOR : actor;
  }

  private String detailJson(Map<String, Object> detail) {
    if (detail == null || detail.isEmpty()) {
      return "{}";
    }
    try {
      return json.writeValueAsString(detail);
    } catch (Exception e) {
      return "{}";
    }
  }
}
