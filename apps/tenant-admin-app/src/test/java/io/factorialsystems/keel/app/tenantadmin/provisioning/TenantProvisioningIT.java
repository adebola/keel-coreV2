package io.factorialsystems.keel.app.tenantadmin.provisioning;

import static org.assertj.core.api.Assertions.assertThat;

import io.factorialsystems.keel.tenant.TenantAdminService;
import io.factorialsystems.keel.tenant.command.CreateTenant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * End-to-end provisioning against a real Postgres: one {@code create} call must produce an ACTIVE
 * tenant, a migrated tenant schema, four COMPLETED saga steps, and a {@code tenant.created} outbox
 * row. The realm step uses the deterministic stub provisioner (no Keycloak). This is the
 * walking-skeleton milestone.
 */
@SpringBootTest
@ActiveProfiles("stub-realm")
@Testcontainers
class TenantProvisioningIT {

  @Container
  static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");

  private static final Logger log = LoggerFactory.getLogger(TenantProvisioningIT.class);

  @DynamicPropertySource
  static void datasource(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> PG.getJdbcUrl() + "&currentSchema=catalog");
    registry.add("spring.datasource.username", PG::getUsername);
    registry.add("spring.datasource.password", PG::getPassword);
  }

  /** Supplies a JwtDecoder so the resource server does not eagerly fetch a (missing) issuer. */
  @TestConfiguration
  static class TestSecurity {
    @Bean
    JwtDecoder jwtDecoder() {
      return token -> {
        throw new UnsupportedOperationException("authentication is not exercised in this test");
      };
    }
  }

  @Autowired TenantAdminService service;
  @Autowired JdbcTemplate jdbc;

  @Test
  void provisions_a_tenant_end_to_end() {
    UUID tenantId = service.create(new CreateTenant("idem-create-1", "Acme MFB"));

    Map<String, Object> tenant =
        jdbc.queryForMap(
            "SELECT state, issuer_uri, schema_name FROM catalog.tenant WHERE tenant_id = ?",
            tenantId);
    assertThat(tenant.get("state")).isEqualTo("ACTIVE");
    assertThat(tenant.get("issuer_uri")).asString().contains("tenant-" + tenantId);
    String schema = (String) tenant.get("schema_name");

    log.info("Tenant provisioned with schema: {}", schema);

    Integer completedSteps =
        jdbc.queryForObject(
            "SELECT count(*) FROM catalog.provisioning_job WHERE tenant_id = ? AND status = 'COMPLETED'",
            Integer.class,
            tenantId);
    assertThat(completedSteps).isEqualTo(4);

    Integer schemaCount =
        jdbc.queryForObject(
            "SELECT count(*) FROM information_schema.schemata WHERE schema_name = ?",
            Integer.class,
            schema);
    assertThat(schemaCount).isEqualTo(1);

    Integer historyTable =
        jdbc.queryForObject(
            "SELECT count(*) FROM information_schema.tables "
                + "WHERE table_schema = ? AND table_name = 'flyway_schema_history'",
            Integer.class,
            schema);
    assertThat(historyTable).isEqualTo(1);

    Integer createdEvents =
        jdbc.queryForObject(
            "SELECT count(*) FROM catalog.outbox WHERE payload_json->>'type' = 'tenant.created'",
            Integer.class);
    assertThat(createdEvents).isGreaterThanOrEqualTo(1);
  }

  @Test
  void create_is_idempotent_on_the_same_key() {
    UUID first = service.create(new CreateTenant("idem-dup", "Dup Co"));
    UUID second = service.create(new CreateTenant("idem-dup", "Dup Co"));

    assertThat(second).isEqualTo(first);
    Integer tenants =
        jdbc.queryForObject(
            "SELECT count(*) FROM catalog.tenant WHERE name = 'Dup Co'", Integer.class);
    assertThat(tenants).isEqualTo(1);
  }
}
