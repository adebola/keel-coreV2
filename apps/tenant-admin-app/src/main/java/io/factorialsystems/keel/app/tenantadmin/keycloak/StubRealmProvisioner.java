package io.factorialsystems.keel.app.tenantadmin.keycloak;

import io.factorialsystems.keel.tenant.spi.RealmProvisioner;
import org.springframework.stereotype.Component;

/**
 * Placeholder realm provisioner: returns a deterministic issuer URI without talking to Keycloak, so
 * the provisioning saga runs end-to-end before the real admin-client integration (Phase 4) lands.
 * Phase 4 introduces the real {@link RealmProvisioner} and profile-guards this stub.
 */
@Component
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
