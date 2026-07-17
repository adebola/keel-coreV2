package io.factorialsystems.keel.app.tenantadmin.stats;

import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Stub {@link TenantUserCount} for {@code stub-realm} (offline dev / ITs, where no {@code Keycloak}
 * bean exists): always {@code null} (unknown). Mirrors {@code StubRealmProvisioner}.
 */
@Component
@Profile("stub-realm")
class StubTenantUserCount implements TenantUserCount {

  @Override
  public Long forTenant(UUID tenantId) {
    return null;
  }
}
