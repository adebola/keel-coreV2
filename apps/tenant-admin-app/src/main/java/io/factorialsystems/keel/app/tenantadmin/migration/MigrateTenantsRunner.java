package io.factorialsystems.keel.app.tenantadmin.migration;

import io.factorialsystems.keel.tenant.spi.SchemaMigrator;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Pre-deploy fan-out: applies the missing migrations to EVERY live tenant schema. Each schema's own
 * flyway_schema_history means only its gap is applied, regardless of when it was created.
 * Continue-and-collect: one tenant's failure is recorded and the batch continues; a non-empty
 * failure set fails the run (non-zero exit).
 *
 * <p>Run as a deploy step: java -jar tenant-admin-app.jar --spring.profiles.active=migrate
 */
@Component
@Profile("migrate")
public class MigrateTenantsRunner implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(MigrateTenantsRunner.class);

  private final JdbcTemplate catalog;
  private final SchemaMigrator migrator;

  public MigrateTenantsRunner(JdbcTemplate catalog, SchemaMigrator migrator) {
    this.catalog = catalog;
    this.migrator = migrator;
  }

  @Override
  public void run(ApplicationArguments args) {

    // Get All Tenants schemas except for closed accounts
    List<String> schemas =
        catalog.queryForList(
            "SELECT schema_name FROM catalog.tenant WHERE state <> 'CLOSED' ORDER BY created_at",
            String.class);

    List<String> failures = new ArrayList<>();
    for (String schema : schemas) {
      try {
        migrator.migrate(schema);
        log.info("migrated tenant schema {}", schema);
      } catch (RuntimeException e) {
        log.error("FAILED migrating {}: {}", schema, e.getMessage());
        failures.add(schema);
      }
    }
    log.info(
        "tenant fan-out complete: {} succeeded, {} failed",
        schemas.size() - failures.size(),
        failures.size());

    if (!failures.isEmpty()) {
      throw new IllegalStateException("Tenant migration failures: " + failures);
    }
  }
}
