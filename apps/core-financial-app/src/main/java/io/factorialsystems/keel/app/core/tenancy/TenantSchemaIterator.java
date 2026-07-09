package io.factorialsystems.keel.app.core.tenancy;

import io.factorialsystems.keel.security.TenantContext;
import java.util.List;
import java.util.function.BiConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Plumbing shared by the outbox relay and the reconciliation jobs: enumerate ACTIVE tenants from
 * the catalog (routing metadata - same precedent as CatalogTenantRegistry), pin {@link
 * TenantContext} so the routed datasource lands in that tenant's schema, run the callback, clear.
 * Continue-and-collect: one tenant's failure never blocks the others. Chosen over a cross-schema
 * UNION view, which would need DDL per tenant and a standing cross-tenant read grant (NFR-2.9).
 */
@Component
public class TenantSchemaIterator {

  private static final Logger log = LoggerFactory.getLogger(TenantSchemaIterator.class);

  public record TenantSchema(String tenantId, String schemaName) {}

  private final JdbcTemplate catalogJdbc;

  public TenantSchemaIterator(@Qualifier("catalogJdbcTemplate") JdbcTemplate catalogJdbc) {
    this.catalogJdbc = catalogJdbc;
  }

  /** Runs {@code work} once per ACTIVE tenant with TenantContext pinned; returns failure count. */
  public int forEachActiveTenant(BiConsumer<String, String> work) {
    List<TenantSchema> tenants =
        catalogJdbc.query(
            "SELECT tenant_id::text AS tenant_id, schema_name FROM catalog.tenant"
                + " WHERE state = 'ACTIVE' ORDER BY created_at",
            (rs, i) -> new TenantSchema(rs.getString("tenant_id"), rs.getString("schema_name")));
    int failures = 0;
    for (TenantSchema tenant : tenants) {
      TenantContext.set(tenant.tenantId(), tenant.schemaName());
      try {
        work.accept(tenant.tenantId(), tenant.schemaName());
      } catch (RuntimeException e) {
        failures++;
        log.error(
            "tenant {} ({}) failed: {}", tenant.tenantId(), tenant.schemaName(), e.getMessage());
      } finally {
        TenantContext.clear();
      }
    }
    return failures;
  }
}
