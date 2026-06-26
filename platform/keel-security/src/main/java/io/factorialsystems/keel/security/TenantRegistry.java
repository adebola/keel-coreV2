package io.factorialsystems.keel.security;

import java.util.Optional;

/**
 * Read-only view of the catalog tenant registry, used by the data plane to map a token issuer
 * (realm) to a tenant + schema. The control plane owns the data; the data plane only reads it.
 * Implementations should cache with a short TTL and invalidate on tenant.suspended events.
 */
public interface TenantRegistry {
  Optional<TenantRouting> findByIssuer(String issuer);
}
