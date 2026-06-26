package io.factorialsystems.keel.app.tenantadmin.security;

import java.util.Collection;
import java.util.Set;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Decides whether a verified token evidences multi-factor authentication, required for privileged
 * tenant operations (FR-1.2.2). A token satisfies MFA when its {@code amr} claim contains a strong
 * authentication method (OTP, hardware key, SMS, or an explicit {@code mfa} marker).
 */
@Component
public class MfaPolicy {

  private static final Set<String> STRONG_FACTORS = Set.of("mfa", "otp", "hwk", "sms");

  public boolean satisfiedBy(Jwt jwt) {
    Object amr = jwt.getClaim("amr");
    if (amr instanceof Collection<?> methods) {
      for (Object method : methods) {
        if (method != null && STRONG_FACTORS.contains(method.toString().toLowerCase())) {
          return true;
        }
      }
    }
    return false;
  }
}
