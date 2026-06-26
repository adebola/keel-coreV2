package io.factorialsystems.keel.app.tenantadmin.keycloak;

import io.factorialsystems.keel.tenant.spi.RealmProvisioner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Placeholder realm provisioner: returns a deterministic issuer URI without talking to Keycloak, so
 * the provisioning saga runs end-to-end without a Keycloak server (unit/integration tests, local
 * dev). The real {@link KeycloakRealmProvisioner} replaces it under the {@code keycloak} profile;
 * this stub is active only when that profile is absent.
 */
@Component
@Profile("!keycloak")
public class StubRealmProvisioner implements RealmProvisioner {

  @Override
  public String createRealm(String tenantId) {
    return "http://localhost:8088/realms/tenant-" + tenantId;
  }

  @Override
  public void deleteRealm(String tenantId) {
    // no-op: the stub creates no real realm to delete.
  }
}
