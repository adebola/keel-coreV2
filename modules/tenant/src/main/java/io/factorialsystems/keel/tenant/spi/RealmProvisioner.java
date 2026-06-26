package io.factorialsystems.keel.tenant.spi;

/**
 * Plumbing port: creates the per-tenant Keycloak realm (realm-per-tenant topology) and returns its
 * issuer URI for the registry. Implemented in the control-plane app.
 */
public interface RealmProvisioner {
  String createRealm(String tenantId);

  /**
   * Compensation: delete a realm created during a failed provisioning. Must be a no-op if the realm
   * does not exist.
   */
  void deleteRealm(String tenantId);
}
