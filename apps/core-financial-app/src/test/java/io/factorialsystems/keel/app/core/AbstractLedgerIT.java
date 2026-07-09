package io.factorialsystems.keel.app.core;

import io.factorialsystems.keel.security.TenantContext;
import io.factorialsystems.keel.security.TenantRegistry;
import io.factorialsystems.keel.security.TenantRouting;
import java.util.Optional;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Data-plane IT harness. Singleton Postgres container (Testcontainers 2.x); the test tenant schema
 * is migrated ONCE through the real per-tenant Flyway timeline ({@code db/migration/tenant}, on the
 * test classpath via the tenant-schema-migrations artifact) - exactly what the provisioner runs in
 * production. The production data plane still performs no DDL.
 *
 * <p>Each test pins {@link TenantContext} so {@code SchemaRoutingDataSource} routes every
 * connection to the test schema, tenant-blind SQL and all.
 */
@SpringBootTest(
    classes = {CoreFinancialApplication.class, AbstractLedgerIT.StubTenantRegistry.class})
public abstract class AbstractLedgerIT {

  protected static final String TENANT_ID = "it-tenant";
  protected static final String SCHEMA = "it_tenant";

  protected static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16-alpine");

  static {
    PG.start();
    Flyway.configure()
        .dataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())
        .schemas(SCHEMA)
        .defaultSchema(SCHEMA)
        .createSchemas(true)
        .locations("classpath:db/migration/tenant")
        .table("flyway_schema_history")
        .load()
        .migrate();
  }

  @DynamicPropertySource
  static void datasourceProps(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", PG::getJdbcUrl);
    registry.add("spring.datasource.username", PG::getUsername);
    registry.add("spring.datasource.password", PG::getPassword);
  }

  @BeforeEach
  void pinTenantContext() {
    TenantContext.set(TENANT_ID, SCHEMA);
  }

  @AfterEach
  void clearTenantContext() {
    TenantContext.clear();
  }

  /** Registry stub: no catalog schema exists in the IT database. */
  @TestConfiguration
  public static class StubTenantRegistry {
    @Bean
    @Primary
    TenantRegistry tenantRegistry() {
      return issuer ->
          Optional.of(new TenantRouting(TENANT_ID, SCHEMA, "ACTIVE", String.valueOf(issuer)));
    }
  }
}
