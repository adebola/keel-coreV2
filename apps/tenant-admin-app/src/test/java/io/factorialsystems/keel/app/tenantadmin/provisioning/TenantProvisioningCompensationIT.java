package io.factorialsystems.keel.app.tenantadmin.provisioning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import io.factorialsystems.keel.tenant.TenantAdminService;
import io.factorialsystems.keel.tenant.command.CreateTenant;
import io.factorialsystems.keel.tenant.exceptions.TenantProvisioningException;
import io.factorialsystems.keel.tenant.spi.RealmProvisioner;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * When a saga step fails after the schema is created, provisioning must compensate: drop the
 * schema, mark the tenant FAILED, and record both the failure and the reversals. The realm step is
 * mocked to throw.
 */
@SpringBootTest
@ActiveProfiles("stub-realm")
@Testcontainers
class TenantProvisioningCompensationIT {

  @Container
  static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");

  @DynamicPropertySource
  static void datasource(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> PG.getJdbcUrl() + "&currentSchema=catalog");
    registry.add("spring.datasource.username", PG::getUsername);
    registry.add("spring.datasource.password", PG::getPassword);
  }

  @TestConfiguration
  static class TestSecurity {
    @Bean
    JwtDecoder jwtDecoder() {
      return token -> {
        throw new UnsupportedOperationException("authentication is not exercised in this test");
      };
    }
  }

  @MockitoBean RealmProvisioner realmProvisioner;

  @Autowired TenantAdminService service;
  @Autowired JdbcTemplate jdbc;

  @Test
  void failed_provision_is_compensated() {
    when(realmProvisioner.createRealm(anyString())).thenThrow(new RuntimeException("realm down"));

    assertThatThrownBy(() -> service.create(new CreateTenant("idem-fail", "Doomed Co")))
        .isInstanceOf(TenantProvisioningException.class);

    Map<String, Object> tenant =
        jdbc.queryForMap(
            "SELECT tenant_id, schema_name, state FROM catalog.tenant WHERE name = 'Doomed Co'");
    assertThat(tenant.get("state")).isEqualTo("FAILED");
    String schema = (String) tenant.get("schema_name");

    Integer schemaCount =
        jdbc.queryForObject(
            "SELECT count(*) FROM information_schema.schemata WHERE schema_name = ?",
            Integer.class,
            schema);
    assertThat(schemaCount).as("tenant schema should have been dropped").isEqualTo(0);

    Integer failedSteps =
        jdbc.queryForObject(
            "SELECT count(*) FROM catalog.provisioning_job WHERE tenant_id = ? AND status = 'FAILED'",
            Integer.class,
            tenant.get("tenant_id"));
    assertThat(failedSteps).isGreaterThanOrEqualTo(1);

    Integer compensatedSteps =
        jdbc.queryForObject(
            "SELECT count(*) FROM catalog.provisioning_job WHERE tenant_id = ? AND status = 'COMPENSATED'",
            Integer.class,
            tenant.get("tenant_id"));
    assertThat(compensatedSteps).as("reversals should be recorded").isGreaterThanOrEqualTo(1);
  }

  @Test
  void retrying_a_failed_provision_with_the_same_key_finishes_it_without_duplicating() {
    // First attempt fails at the realm step. (do* style: re-stubbing a throwing method with when()
    // would invoke it and throw during setup.)
    doThrow(new RuntimeException("realm down")).when(realmProvisioner).createRealm(anyString());
    assertThatThrownBy(() -> service.create(new CreateTenant("idem-retry", "Retry Co")))
        .isInstanceOf(TenantProvisioningException.class);

    // The realm comes back; retry with the SAME idempotency key.
    doReturn("http://localhost:8088/realms/tenant-x")
        .when(realmProvisioner)
        .createRealm(anyString());
    var tenantId = service.create(new CreateTenant("idem-retry", "Retry Co"));

    Integer rows =
        jdbc.queryForObject(
            "SELECT count(*) FROM catalog.tenant WHERE name = 'Retry Co'", Integer.class);
    assertThat(rows).as("retry must not create a second tenant").isEqualTo(1);

    String state =
        jdbc.queryForObject(
            "SELECT state FROM catalog.tenant WHERE tenant_id = ?", String.class, tenantId);
    assertThat(state).as("the resumed provision should now be ACTIVE").isEqualTo("ACTIVE");
  }
}
