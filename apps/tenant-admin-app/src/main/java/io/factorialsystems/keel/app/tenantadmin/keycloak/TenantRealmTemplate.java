package io.factorialsystems.keel.app.tenantadmin.keycloak;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import org.keycloak.representations.idm.RealmRepresentation;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Loads the versioned tenant realm template — the default RBAC roles, the confidential {@code
 * tenant-api} service-account client, and the capability client scopes (FR-1.2.3) — and stamps a
 * fresh {@link RealmRepresentation} per tenant. Each call returns an independent copy, so callers
 * may mutate it without affecting the shared template.
 */
@Component
public class TenantRealmTemplate {

  /** Bump when the template's RBAC/client shape changes; recorded on every provisioned realm. */
  public static final String VERSION = "v2";

  private static final String TEMPLATE = "keycloak/tenant-realm-template.json";
  private static final String VERSION_ATTRIBUTE = "keel.template.version";

  // Jackson 3: mappers are immutable; configure via the builder. JsonMapper is-a ObjectMapper.
  private final ObjectMapper json =
      JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
  private final byte[] templateBytes;

  public TenantRealmTemplate() {
    this.templateBytes = readTemplate();
  }

  /**
   * A fresh realm representation for a tenant: the opaque {@code realmName} (tenant-&lt;id&gt;)
   * stays the realm identity, while {@code displayName} — the organisation's name — becomes the
   * human-readable label shown in the admin console and, HTML-escaped, on the tenant's login page.
   * Falls back to the realm name if the display name is blank. Enabled and stamped with the
   * template version. Mutating the returned object never affects a later call.
   */
  public RealmRepresentation forTenant(String realmName, String displayName) {
    RealmRepresentation realm = parse();
    realm.setRealm(realmName);
    realm.setEnabled(true);

    String readable =
        (displayName == null || displayName.isBlank()) ? realmName : displayName.strip();
    realm.setDisplayName(readable);
    // displayNameHtml is rendered as raw HTML by the login theme; escape the org-supplied name.
    realm.setDisplayNameHtml(escapeHtml(readable));

    Map<String, String> attributes =
        realm.getAttributes() == null ? new HashMap<>() : realm.getAttributes();
    attributes.put(VERSION_ATTRIBUTE, VERSION);
    realm.setAttributes(attributes);
    return realm;
  }

  private static String escapeHtml(String value) {
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;");
  }

  public String version() {
    return VERSION;
  }

  private RealmRepresentation parse() {
    try {
      return json.readValue(templateBytes, RealmRepresentation.class);
    } catch (JacksonException e) {
      // Jackson 3 read failures are unchecked; wrap for a clear provisioning error.
      throw new IllegalStateException("invalid tenant realm template " + TEMPLATE, e);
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
