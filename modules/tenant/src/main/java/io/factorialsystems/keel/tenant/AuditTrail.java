package io.factorialsystems.keel.tenant;

/**
 * Published port for the append-only authorization/audit trail (FR-1.2.6). The control-plane API
 * records an entry for every privileged operation (success, denial, or failure). Implemented inside
 * the tenant module over {@code catalog.audit_log}.
 */
public interface AuditTrail {
  void record(AuditEntry entry);
}
