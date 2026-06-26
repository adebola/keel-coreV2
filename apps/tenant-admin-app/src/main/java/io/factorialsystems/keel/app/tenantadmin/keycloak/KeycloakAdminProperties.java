package io.factorialsystems.keel.app.tenantadmin.keycloak;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Master-realm admin connection used only by the control plane to provision tenant realms. Realm
 * creation is a master-realm privilege, which is why it lives here and never in the data plane. The
 * client secret is injected from the environment (sops) and must never be logged.
 */
@Setter
@Getter
@ConfigurationProperties(prefix = "keel.keycloak")
public class KeycloakAdminProperties {

  /** Public base URL of the Keycloak server (also the issuer base), e.g. https://id.keel.io . */
  private String baseUrl = "http://localhost:8088";

  /** Realm used for admin operations (holds the keel-provisioner service account). */
  private String adminRealm = "master";

  /** Confidential client backing the keel-provisioner identity. */
  private String clientId = "keel-provisioner";

  /** Client secret for {@link #clientId}; from env/sops, never logged. */
  private String clientSecret = "";

}
