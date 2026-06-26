package io.factorialsystems.keel.app.core.config;

import io.factorialsystems.keel.security.TenantRegistry;
import io.factorialsystems.keel.security.TenantRouting;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Reads the catalog tenant registry (read-only) with a short TTL cache. The registry is platform
 * ROUTING metadata, not a tenant business table, so reading it from the data plane is not a
 * cross-tenant business read. Invalidate on tenant.suspended once the event consumer exists; until
 * then the TTL bounds staleness.
 */
@Component
class CatalogTenantRegistry implements TenantRegistry {

  private static final long TTL_MS = 30_000;

  private final JdbcTemplate jdbc;
  private final ConcurrentHashMap<String, Cached> cache = new ConcurrentHashMap<>();

  CatalogTenantRegistry(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<TenantRouting> findByIssuer(String issuer) {
    Cached hit = cache.get(issuer);
    if (hit != null && hit.expiresAt > System.currentTimeMillis()) {
      return Optional.ofNullable(hit.routing);
    }
    Optional<TenantRouting> loaded = load(issuer);
    cache.put(issuer, new Cached(loaded.orElse(null), System.currentTimeMillis() + TTL_MS));
    return loaded;
  }

  private Optional<TenantRouting> load(String issuer) {
    return jdbc
        .query(
            "SELECT tenant_id, schema_name, state, issuer_uri FROM catalog.tenant WHERE issuer_uri = ?",
            (rs, i) ->
                new TenantRouting(
                    rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)),
            issuer)
        .stream()
        .findFirst();
  }

  private record Cached(TenantRouting routing, long expiresAt) {}
}
