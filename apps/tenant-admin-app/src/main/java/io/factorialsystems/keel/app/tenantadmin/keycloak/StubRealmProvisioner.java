package io.factorialsystems.keel.app.tenantadmin.keycloak;

import io.factorialsystems.keel.tenant.spi.RealmProvisioner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Placeholder realm provisioner: returns a deterministic issuer URI <em>without creating a real
 * Keycloak realm</em>. It exists only so the saga can run without a Keycloak server in tests and
 * offline dev, and is active ONLY under the explicit {@code stub-realm} profile. The real {@link
 * KeycloakRealmProvisioner} is the default — so a normally-run app never silently provisions a
 * tenant with a fake realm.
 */
@Component
@Profile("stub-realm")
public class StubRealmProvisioner implements RealmProvisioner {

  @Override
  public String createRealm(String tenantId, String displayName) {
    // Stub: no real realm, so the display name is irrelevant here.
    return "http://localhost:8088/realms/tenant-" + tenantId;
  }

  @Override
  public void deleteRealm(String tenantId) {
    // no-op: the stub creates no real realm to delete.
  }
}
