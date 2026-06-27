package io.factorialsystems.keel.app.tenantadmin.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * MFA is satisfied by a real Keycloak step-up ({@code acr} ∈ accepted values) OR a strong {@code
 * amr} factor — so production can enforce LoA via config while other IdPs / the dev mapper still
 * work (FR-1.2.2).
 */
class MfaPolicyTest {

  private static Jwt jwt(String claim, Object value) {
    return Jwt.withTokenValue("t").header("alg", "none").claim(claim, value).build();
  }

  private static MfaPolicy policy(Set<String> acrValues, Set<String> amrFactors) {
    MfaProperties p = new MfaProperties();
    p.setAcrValues(acrValues);
    p.setAmrFactors(amrFactors);
    return new MfaPolicy(p);
  }

  @Test
  void satisfied_when_amr_contains_a_strong_factor() {
    assertThat(policy(Set.of(), Set.of("otp")).satisfiedBy(jwt("amr", List.of("pwd", "otp"))))
        .isTrue();
  }

  @Test
  void amr_match_is_case_insensitive() {
    assertThat(policy(Set.of(), Set.of("otp")).satisfiedBy(jwt("amr", List.of("OTP")))).isTrue();
  }

  @Test
  void not_satisfied_when_amr_weak_and_no_acr() {
    assertThat(policy(Set.of("gold"), Set.of("otp")).satisfiedBy(jwt("amr", List.of("pwd"))))
        .isFalse();
  }

  @Test
  void satisfied_when_acr_is_an_accepted_value() {
    assertThat(policy(Set.of("gold"), Set.of("otp")).satisfiedBy(jwt("acr", "gold"))).isTrue();
  }

  @Test
  void not_satisfied_when_acr_not_accepted() {
    assertThat(policy(Set.of("gold"), Set.of("otp")).satisfiedBy(jwt("acr", "silver"))).isFalse();
  }

  @Test
  void acr_satisfies_even_when_amr_absent() {
    assertThat(policy(Set.of("2"), Set.of("otp")).satisfiedBy(jwt("acr", "2"))).isTrue();
  }

  @Test
  void not_satisfied_without_any_mfa_evidence() {
    assertThat(policy(Set.of("gold"), Set.of("otp")).satisfiedBy(jwt("sub", "user"))).isFalse();
  }
}
