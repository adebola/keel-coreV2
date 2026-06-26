package io.factorialsystems.keel.app.tenantadmin.keycloak;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import org.keycloak.representations.idm.RealmRepresentation;
import org.springframework.stereotype.Component;

/**
 * Loads the versioned tenant realm template — the default RBAC roles, the confidential {@code
 * tenant-api} service-account client, and the capability client scopes (FR-1.2.3) — and stamps a
 * fresh {@link RealmRepresentation} per tenant. Each call returns an independent copy, so callers
 * may mutate it without affecting the shared template.
 */
@Component
public class TenantRealmTemplate {

  /** Bump when the template's RBAC/client shape changes; recorded on every provisioned realm. */
  public static final String VERSION = "v1";

  private static final String TEMPLATE = "keycloak/tenant-realm-template.json";
  private static final String VERSION_ATTRIBUTE = "keel.template.version";

  private final ObjectMapper json =
      new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
  private final byte[] templateBytes;

  public TenantRealmTemplate() {
    this.templateBytes = readTemplate();
  }

  /**
   * A fresh realm representation named {@code realmName}, enabled, and stamped with the template
   * version. Mutating the returned object never affects a later call.
   */
  public RealmRepresentation forTenant(String realmName) {
    RealmRepresentation realm = parse();
    realm.setRealm(realmName);
    realm.setEnabled(true);
    realm.setDisplayName(realmName);

    Map<String, String> attributes =
        realm.getAttributes() == null ? new HashMap<>() : realm.getAttributes();
    attributes.put(VERSION_ATTRIBUTE, VERSION);
    realm.setAttributes(attributes);
    return realm;
  }

  public String version() {
    return VERSION;
  }

  private RealmRepresentation parse() {
    try {
      return json.readValue(templateBytes, RealmRepresentation.class);
    } catch (IOException e) {
      throw new UncheckedIOException("invalid tenant realm template " + TEMPLATE, e);
    }
  }

  private static byte[] readTemplate() {
    try (InputStream in =
        TenantRealmTemplate.class.getClassLoader().getResourceAsStream(TEMPLATE)) {
      if (in == null) {
        throw new IllegalStateException("missing tenant realm template on classpath: " + TEMPLATE);
      }
      return in.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException("cannot read tenant realm template " + TEMPLATE, e);
    }
  }
}
