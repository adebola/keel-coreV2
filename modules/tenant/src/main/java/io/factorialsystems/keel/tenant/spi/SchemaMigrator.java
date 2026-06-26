package io.factorialsystems.keel.tenant.spi;

/**
 * Plumbing port: applies the tenant-schema migration timeline to ONE schema. Implemented in the
 * control-plane app (which has Flyway + the migration scripts); kept out of the domain, so
 * migration running stays plumbing, not domain logic.
 */
public interface SchemaMigrator {
  void migrate(String schemaName);

  /**
   * Compensation: drop a schema created during a failed provisioning. Safe because at that point
   * the schema holds only the freshly-applied baseline, no business data. Must be a no-op if the
   * schema does not exist.
   */
  void drop(String schemaName);
}
