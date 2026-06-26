package io.factorialsystems.keel.app.tenantadmin.security;

/** A privileged operation was attempted with a token that does not evidence MFA (HTTP 403). */
public class MfaRequiredException extends RuntimeException {
  public MfaRequiredException() {
    super("multi-factor authentication is required for this operation");
  }
}
