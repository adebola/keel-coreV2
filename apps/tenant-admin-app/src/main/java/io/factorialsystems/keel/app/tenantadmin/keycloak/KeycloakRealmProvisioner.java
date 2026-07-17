package io.factorialsystems.keel.app.tenantadmin.keycloak;

import io.factorialsystems.keel.tenant.spi.RealmProvisioner;
import jakarta.ws.rs.NotFoundException;
import org.keycloak.admin.client.Keycloak;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Real {@link RealmProvisioner}: creates the per-tenant Keycloak realm from the versioned template
 * via the master-realm admin client, and returns its issuer URI for the registry (realm = tenant,
 * ADR-0011). Idempotent — re-invoking reconciles an existing realm instead of failing — so the
 * provisioning saga's REALM_CREATE step is safe to resume, and compensation (deleteRealm) is a
 * no-op when the realm is absent. Wired only under the {@code keycloak} profile; otherwise the
 * deterministic stub is used.
 */
public class KeycloakRealmProvisioner implements RealmProvisioner {

  private static final Logger log = LoggerFactory.getLogger(KeycloakRealmProvisioner.class);

  private final Keycloak admin;
  private final TenantRealmTemplate template;
  private final String issuerBaseUrl;

  public KeycloakRealmProvisioner(
      Keycloak admin, TenantRealmTemplate template, String issuerBaseUrl) {
    this.admin = admin;
    this.template = template;
    this.issuerBaseUrl = stripTrailingSlash(issuerBaseUrl);
  }

  @Override
  public String createRealm(String tenantId, String displayName) {
    String realmName = realmName(tenantId);
    if (realmExists(realmName)) {
      log.info(
          "realm {} already exists - reconciling from template {}", realmName, template.version());
      admin.realm(realmName).update(template.forTenant(realmName, displayName));
    } else {
      log.info("creating realm {} from template {}", realmName, template.version());
      admin.realms().create(template.forTenant(realmName, displayName));
    }
    return issuerUri(realmName);
  }

  @Override
  public void deleteRealm(String tenantId) {
    String realmName = realmName(tenantId);
    if (realmExists(realmName)) {
      log.info("deleting realm {}", realmName);
      admin.realm(realmName).remove();
    }
  }

  private boolean realmExists(String realmName) {
    try {
      admin.realm(realmName).toRepresentation();
      return true;
    } catch (NotFoundException e) {
      return false;
    }
  }

  private String issuerUri(String realmName) {
    return issuerBaseUrl + "/realms/" + realmName;
  }

  private static String realmName(String tenantId) {
    return "tenant-" + tenantId;
  }

  private static String stripTrailingSlash(String url) {
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }
}
