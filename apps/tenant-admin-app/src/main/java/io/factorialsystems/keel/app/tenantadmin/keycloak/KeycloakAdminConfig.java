package io.factorialsystems.keel.app.tenantadmin.keycloak;

import org.keycloak.OAuth2Constants;
import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.KeycloakBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Wires the real Keycloak admin client and {@link KeycloakRealmProvisioner} under the {@code
 * keycloak} profile. Without that profile (unit/integration tests, local dev without a Keycloak
 * server) the {@link StubRealmProvisioner} is used instead. Activate in real deployments with
 * {@code SPRING_PROFILES_ACTIVE=keycloak}.
 */
@Configuration
@Profile("keycloak")
@EnableConfigurationProperties(KeycloakAdminProperties.class)
class KeycloakAdminConfig {

  @Bean(destroyMethod = "close")
  Keycloak keycloakAdminClient(KeycloakAdminProperties props) {
    return KeycloakBuilder.builder()
        .serverUrl(props.getBaseUrl())
        .realm(props.getAdminRealm())
        .grantType(OAuth2Constants.CLIENT_CREDENTIALS)
        .clientId(props.getClientId())
        .clientSecret(props.getClientSecret())
        .build();
  }

  @Bean
  KeycloakRealmProvisioner keycloakRealmProvisioner(
      Keycloak admin, TenantRealmTemplate template, KeycloakAdminProperties props) {
    return new KeycloakRealmProvisioner(admin, template, props.getBaseUrl());
  }
}
