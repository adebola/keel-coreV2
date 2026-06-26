package io.factorialsystems.keel.app.tenantadmin.migration;

import io.factorialsystems.keel.tenant.spi.SchemaMigrator;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.stereotype.Component;

/**
 * Plumbing: applies classpath:db/migration/tenant to ONE schema, with the history table living
 * inside that schema. Used by the provisioner (new tenant) and the fan-out runner (existing
 * tenants). Per-connection lock/statement timeouts prevent a stuck migration from hanging a
 * fan-out.
 */
@Component
public class FlywaySchemaMigrator implements SchemaMigrator {

  private final DataSource dataSource; // privileged (DDL)

  public FlywaySchemaMigrator(DataSource dataSource) {
    this.dataSource = dataSource;
  }

  @Override
  public void migrate(String schemaName) {
    Flyway.configure()
        .dataSource(dataSource)
        .schemas(schemaName)
        .defaultSchema(schemaName)
        .createSchemas(true)
        .locations("classpath:db/migration/tenant")
        .table("flyway_schema_history")
        .initSql("SET lock_timeout = '5s'; SET statement_timeout = '5min'")
        .load()
        .migrate();
  }

  @Override
  public void drop(String schemaName) {
    if (!schemaName.matches("[A-Za-z0-9_]+")) {
      throw new IllegalArgumentException("illegal schema name: " + schemaName);
    }
    try (Connection c = dataSource.getConnection();
        Statement st = c.createStatement()) {
      st.execute("DROP SCHEMA IF EXISTS \"" + schemaName + "\" CASCADE");
    } catch (SQLException e) {
      throw new IllegalStateException("failed to drop schema " + schemaName, e);
    }
  }
}
