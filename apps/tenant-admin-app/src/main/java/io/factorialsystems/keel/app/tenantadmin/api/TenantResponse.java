package io.factorialsystems.keel.app.tenantadmin.api;

import io.factorialsystems.keel.tenant.Tenant;

/** Public view of a tenant (no issuer/timestamps; those stay inside the module). */
public record TenantResponse(String id, String name, String schemaName, String state) {

  static TenantResponse from(Tenant tenant) {
    return new TenantResponse(
        tenant.tenantId().toString(), tenant.name(), tenant.schemaName(), tenant.state().name());
  }
}
