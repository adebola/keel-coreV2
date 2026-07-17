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
    RealmRepresentation realm = template.forTenant("tenant-abc", "Abacus MFB");

    assertThat(realm.getRealm()).isEqualTo("tenant-abc");
    assertThat(realm.isEnabled()).isTrue();
  }

  @Test
  void sets_a_readable_display_name_from_the_organisation_name() {
    // The realm name stays the opaque tenant-<id>; the display name is the human-readable org name
    // shown in the admin console and (via displayNameHtml) on the tenant's login page.
    RealmRepresentation realm = template.forTenant("tenant-abc", "Abacus MFB");

    assertThat(realm.getDisplayName()).isEqualTo("Abacus MFB");
    assertThat(realm.getDisplayNameHtml()).isEqualTo("Abacus MFB");
  }

  @Test
  void html_escapes_the_display_name_for_the_login_page() {
    RealmRepresentation realm = template.forTenant("tenant-x", "A&B <Holdings>");

    assertThat(realm.getDisplayName()).isEqualTo("A&B <Holdings>");
    assertThat(realm.getDisplayNameHtml()).isEqualTo("A&amp;B &lt;Holdings&gt;");
  }

  @Test
  void falls_back_to_the_realm_name_when_the_display_name_is_blank() {
    RealmRepresentation realm = template.forTenant("tenant-x", "  ");

    assertThat(realm.getDisplayName()).isEqualTo("tenant-x");
  }

  @Test
  void defines_the_four_default_tenant_roles() {
    List<String> roles =
        template.forTenant("tenant-abc", "Abacus MFB").getRoles().getRealm().stream()
            .map(RoleRepresentation::getName)
            .toList();

    assertThat(roles)
        .contains("tenant-admin", "tenant-developer", "tenant-operator", "tenant-viewer");
  }

  @Test
  void defines_a_confidential_service_account_api_client_with_pkce() {
    ClientRepresentation api =
        template.forTenant("tenant-abc", "Abacus MFB").getClients().stream()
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
        template.forTenant("tenant-abc", "Abacus MFB").getClientScopes().stream()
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
    RealmRepresentation a = template.forTenant("tenant-a", "Org A");
    RealmRepresentation b = template.forTenant("tenant-b", "Org B");

    assertThat(a.getRealm()).isEqualTo("tenant-a");
    assertThat(b.getRealm()).isEqualTo("tenant-b");
  }
}
