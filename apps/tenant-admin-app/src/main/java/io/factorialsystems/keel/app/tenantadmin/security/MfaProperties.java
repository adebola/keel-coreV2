package io.factorialsystems.keel.app.tenantadmin.security;

import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configures what counts as multi-factor authentication for privileged operations (FR-1.2.2). A
 * token passes if its {@code acr} is one of {@link #acrValues} (Keycloak step-up / Level of
 * Assurance — the production mechanism) OR its {@code amr} contains one of {@link #amrFactors} (a
 * strong factor, supporting other IdPs and the dev mapper).
 *
 * <p>Production tightens MFA by setting {@code keel.security.mfa.acr-values} to the realm's MFA
 * {@code acr} (e.g. {@code gold}) so the gate reflects a real second factor without code changes.
 */
@ConfigurationProperties(prefix = "keel.security.mfa")
public class MfaProperties {

  /** Accepted {@code acr} values (Keycloak LoA step-up). Empty by default; set per environment. */
  private Set<String> acrValues = new LinkedHashSet<>();

  /** Strong {@code amr} factors, matched case-insensitively. */
  private Set<String> amrFactors = new LinkedHashSet<>(Set.of("mfa", "otp", "hwk", "sms"));

  public Set<String> getAcrValues() {
    return acrValues;
  }

  public void setAcrValues(Set<String> acrValues) {
    this.acrValues = acrValues;
  }

  public Set<String> getAmrFactors() {
    return amrFactors;
  }

  public void setAmrFactors(Set<String> amrFactors) {
    this.amrFactors = amrFactors;
  }
}
