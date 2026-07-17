package io.factorialsystems.keel.app.tenantadmin.keycloak;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.ws.rs.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.RealmResource;
import org.keycloak.admin.client.resource.RealmsResource;
import org.keycloak.representations.idm.RealmRepresentation;
import org.mockito.ArgumentCaptor;

/**
 * The realm provisioner must be idempotent so the REALM_CREATE saga step can be safely resumed
 * (ADR-0011): create when absent, reconcile when present, and never fail compensation on a missing
 * realm.
 */
class KeycloakRealmProvisionerTest {

  private static final String BASE = "https://id.keel.test";

  private final Keycloak admin = mock(Keycloak.class);
  private final RealmsResource realms = mock(RealmsResource.class);
  private final RealmResource realmResource = mock(RealmResource.class);

  private KeycloakRealmProvisioner provisioner;

  @BeforeEach
  void setUp() {
    when(admin.realms()).thenReturn(realms);
    when(admin.realm(anyString())).thenReturn(realmResource);
    provisioner = new KeycloakRealmProvisioner(admin, new TenantRealmTemplate(), BASE);
  }

  @Test
  void createRealm_creates_from_template_when_absent_and_returns_issuer() {
    when(realmResource.toRepresentation()).thenThrow(new NotFoundException());

    String issuer = provisioner.createRealm("abc-123", "Abacus MFB");

    ArgumentCaptor<RealmRepresentation> created =
        ArgumentCaptor.forClass(RealmRepresentation.class);
    verify(realms).create(created.capture());
    assertThat(created.getValue().getRealm()).isEqualTo("tenant-abc-123");
    // The opaque realm id stays derived from the tenant id; the org name is the readable label.
    assertThat(created.getValue().getDisplayName()).isEqualTo("Abacus MFB");
    assertThat(issuer).isEqualTo(BASE + "/realms/tenant-abc-123");
  }

  @Test
  void createRealm_is_idempotent_and_reconciles_when_the_realm_exists() {
    when(realmResource.toRepresentation()).thenReturn(new RealmRepresentation());

    String issuer = provisioner.createRealm("abc-123", "Abacus MFB");

    verify(realms, never()).create(any());
    verify(realmResource).update(any(RealmRepresentation.class));
    assertThat(issuer).isEqualTo(BASE + "/realms/tenant-abc-123");
  }

  @Test
  void deleteRealm_removes_an_existing_realm() {
    when(realmResource.toRepresentation()).thenReturn(new RealmRepresentation());

    provisioner.deleteRealm("abc-123");

    verify(realmResource).remove();
  }

  @Test
  void deleteRealm_is_a_noop_when_the_realm_is_absent() {
    when(realmResource.toRepresentation()).thenThrow(new NotFoundException());

    provisioner.deleteRealm("abc-123");

    verify(realmResource, never()).remove();
  }
}
