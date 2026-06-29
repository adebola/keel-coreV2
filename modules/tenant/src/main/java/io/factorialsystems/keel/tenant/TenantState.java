package io.factorialsystems.keel.tenant;

public enum TenantState {
  PROVISIONING,
  ACTIVE,
  SUSPENDED,
  CLOSED,
  /** Provisioning failed and its side effects were compensated; terminal, never made live. */
  FAILED
}
