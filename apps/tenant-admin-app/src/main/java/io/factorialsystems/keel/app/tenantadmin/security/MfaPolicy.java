package io.factorialsystems.keel.app.tenantadmin.security;

import java.util.Collection;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Decides whether a verified token evidences multi-factor authentication, required for privileged
 * tenant operations (FR-1.2.2). Satisfied when the token's {@code acr} is an accepted step-up value
 * (Keycloak Level of Assurance — the production mechanism) OR its {@code amr} contains a configured
 * strong factor (other IdPs / the dev mapper). Both sets come from {@link MfaProperties}.
 */
@Component
public class MfaPolicy {

  private final MfaProperties properties;

  public MfaPolicy(MfaProperties properties) {
    this.properties = properties;
  }

  public boolean satisfiedBy(Jwt jwt) {
    return acrAccepted(jwt) || amrHasStrongFactor(jwt);
  }

  private boolean acrAccepted(Jwt jwt) {
    String acr = jwt.getClaimAsString("acr");
    return acr != null && properties.getAcrValues().contains(acr);
  }

  private boolean amrHasStrongFactor(Jwt jwt) {
    Object amr = jwt.getClaim("amr");
    if (amr instanceof Collection<?> methods) {
      for (Object method : methods) {
        if (method != null && containsIgnoreCase(properties.getAmrFactors(), method.toString())) {
          return true;
        }
      }
    }
    return false;
  }

  private static boolean containsIgnoreCase(Iterable<String> factors, String value) {
    for (String factor : factors) {
      if (factor.equalsIgnoreCase(value)) {
        return true;
      }
    }
    return false;
  }
}
