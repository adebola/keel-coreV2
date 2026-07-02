package io.factorialsystems.keel.app.tenantadmin;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Shared base for tenant-admin integration tests. Uses the Testcontainers singleton-container
 * pattern (Testcontainers 2.x package layout): one Postgres is started once on class load and
 * reused across every IT class, then reaped by Ryuk at JVM exit - no per-class start/stop. The
 * catalog schema is pinned on the JDBC URL. Assertions in the ITs are scoped to random UUIDs,
 * limits, or {@code >=} counts, so a shared database is safe; Flyway on {@code catalog} is
 * idempotent across the sequentially-run classes.
 *
 * <p>Subclasses add their own containers/properties as needed (e.g. Kafka in the relay IT) via an
 * additional {@code @DynamicPropertySource} method.
 */
public abstract class AbstractTenantAdminIT {

  // Testcontainers 2.x: PostgreSQLContainer is no longer generic (was PostgreSQLContainer<SELF>).
  protected static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16-alpine");

  static {
    PG.start();
  }

  @DynamicPropertySource
  static void datasourceProps(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> PG.getJdbcUrl() + "&currentSchema=catalog");
    registry.add("spring.datasource.username", PG::getUsername);
    registry.add("spring.datasource.password", PG::getPassword);
  }
}
