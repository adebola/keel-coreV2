package io.factorialsystems.keel.app.tenantadmin.provisioning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.factorialsystems.keel.tenant.TenantAdminService;
import io.factorialsystems.keel.tenant.command.CloseTenant;
import io.factorialsystems.keel.tenant.command.CreateTenant;
import io.factorialsystems.keel.tenant.command.ResumeTenant;
import io.factorialsystems.keel.tenant.command.SuspendTenant;
import io.factorialsystems.keel.tenant.exceptions.IllegalTenantTransitionException;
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

/** Exercises the suspend / resume / close state machine, invalid transitions, and idempotency. */
@SpringBootTest
@ActiveProfiles("stub-realm")
@Testcontainers
class TenantLifecycleIT {

  @Container
  static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");

  private static final Logger log = LoggerFactory.getLogger(TenantLifecycleIT.class);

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

  @Autowired TenantAdminService service;
  @Autowired JdbcTemplate jdbc;

  @Test
  void suspend_resume_close_happy_path() {
    UUID id = service.create(new CreateTenant("idem-lifecycle", "Lifecycle Co"));

    service.suspend(new SuspendTenant("s-1", id, "fraud review"));
    assertState(id, "SUSPENDED");
    assertOutboxHas("tenant.suspended");

    service.resume(new ResumeTenant("r-1", id));
    assertState(id, "ACTIVE");
    assertOutboxHas("tenant.resumed");

    service.close(new CloseTenant("c-1", id, "offboarding"));
    assertState(id, "CLOSED");
    assertOutboxHas("tenant.closed");
  }

  @Test
  void invalid_transition_is_rejected() {
    UUID id = service.create(new CreateTenant("idem-bad", "Bad Transition Co"));

    // Resuming an ACTIVE tenant is not a legal transition.
    assertThatThrownBy(() -> service.resume(new ResumeTenant("r-x", id)))
        .isInstanceOf(IllegalTenantTransitionException.class);
    assertState(id, "ACTIVE");
  }

  @Test
  void suspend_is_idempotent_on_replay() {
    UUID id = service.create(new CreateTenant("idem-isuspend", "Idem Suspend Co"));

    service.suspend(new SuspendTenant("s-idem", id, "reason"));
    service.suspend(new SuspendTenant("s-idem", id, "reason")); // replay, same key -> no-op

    assertState(id, "SUSPENDED");
  }

  private void assertState(UUID id, String expected) {
    String state =
        jdbc.queryForObject(
            "SELECT state FROM catalog.tenant WHERE tenant_id = ?", String.class, id);
    assertThat(state).isEqualTo(expected);
  }

  private void assertOutboxHas(String type) {
    Integer count =
        jdbc.queryForObject(
            "SELECT count(*) FROM catalog.outbox WHERE payload_json->>'type' = ?",
            Integer.class,
            type);
    assertThat(count).isGreaterThanOrEqualTo(1);
  }
}
