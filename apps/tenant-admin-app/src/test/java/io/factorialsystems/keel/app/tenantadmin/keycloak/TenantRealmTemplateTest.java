package io.factorialsystems.keel.app.tenantadmin.keycloak;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.ClientScopeRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;

/** The realm template is the single source of the default tenant RBAC model (FR-1.2.3). */
class TenantRealmTemplateTest {

  private final TenantRealmTemplate template = new TenantRealmTemplate();

  @Test
  void forTenant_names_and_enables_the_realm() {
    RealmRepresentation realm = template.forTenant("tenant-abc");

    assertThat(realm.getRealm()).isEqualTo("tenant-abc");
    assertThat(realm.isEnabled()).isTrue();
  }

  @Test
  void defines_the_four_default_tenant_roles() {
    List<String> roles =
        template.forTenant("tenant-abc").getRoles().getRealm().stream()
            .map(RoleRepresentation::getName)
            .toList();

    assertThat(roles)
        .contains("tenant-admin", "tenant-developer", "tenant-operator", "tenant-viewer");
  }

  @Test
  void defines_a_confidential_service_account_api_client_with_pkce() {
    ClientRepresentation api =
        template.forTenant("tenant-abc").getClients().stream()
            .filter(c -> "tenant-api".equals(c.getClientId()))
            .findFirst()
            .orElseThrow();

    assertThat(api.isPublicClient()).isFalse();
    assertThat(api.isServiceAccountsEnabled()).isTrue();
    assertThat(api.getAttributes()).containsEntry("pkce.code.challenge.method", "S256");
  }

  @Test
  void defines_the_capability_client_scopes() {
    List<String> scopes =
        template.forTenant("tenant-abc").getClientScopes().stream()
            .map(ClientScopeRepresentation::getName)
            .toList();

    assertThat(scopes)
        .contains(
            "ledger:read",
            "ledger:write",
            "ledger:post",
            "ledger:reverse",
            "ledger:admin",
            "account:open",
            "transfer:execute",
            "customer:register",
            "compliance:screen");
  }

  @Test
  void records_a_template_version() {
    assertThat(template.version()).isNotBlank();
  }

  @Test
  void returns_an_independent_copy_per_call() {
    RealmRepresentation a = template.forTenant("tenant-a");
    RealmRepresentation b = template.forTenant("tenant-b");

    assertThat(a.getRealm()).isEqualTo("tenant-a");
    assertThat(b.getRealm()).isEqualTo("tenant-b");
  }
}
