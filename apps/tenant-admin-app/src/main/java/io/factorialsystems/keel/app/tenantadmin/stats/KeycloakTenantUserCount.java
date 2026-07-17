package io.factorialsystems.keel.app.tenantadmin.stats;

import java.util.UUID;
import org.keycloak.admin.client.Keycloak;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Real {@link TenantUserCount}: counts users in the tenant's realm ({@code tenant-<id>}) via the
 * master-realm admin client. The DEFAULT (active unless {@code stub-realm}), mirroring {@code
 * KeycloakRealmProvisioner}. Any failure (realm absent, Keycloak unreachable) yields {@code null}
 * rather than failing the stats view.
 */
@Component
@Profile("!stub-realm")
class KeycloakTenantUserCount implements TenantUserCount {

  private static final Logger log = LoggerFactory.getLogger(KeycloakTenantUserCount.class);

  private final Keycloak admin;

  KeycloakTenantUserCount(Keycloak admin) {
    this.admin = admin;
  }

  @Override
  public Long forTenant(UUID tenantId) {
    String realmName = "tenant-" + tenantId;
    try {
      return admin.realm(realmName).users().count().longValue();
    } catch (RuntimeException e) {
      log.warn("user count unavailable for realm {}: {}", realmName, e.getMessage());
      return null;
    }
  }
}
