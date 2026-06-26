package io.factorialsystems.keel.tenant.exceptions;

import io.factorialsystems.keel.tenant.TenantState;

/** A requested lifecycle transition is not allowed from the tenant's current state (HTTP 409). */
public class IllegalTenantTransitionException extends RuntimeException {
  public IllegalTenantTransitionException(TenantState from, String action) {
    super("cannot " + action + " a tenant in state " + from);
  }
}
