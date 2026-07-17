package io.factorialsystems.keel.app.tenantadmin.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.factorialsystems.keel.app.tenantadmin.AbstractTenantAdminIT;
import io.factorialsystems.keel.tenant.TenantAdminService;
import io.factorialsystems.keel.tenant.command.CreateTenant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Drives the tenant control-plane API over HTTP against a real Postgres: provisioning, reads,
 * lifecycle transitions, authorization (role AND scope), MFA enforcement, idempotency, and RFC 7807
 * errors (§8). Authentication is injected with spring-security-test's jwt() post-processor, so the
 * resource server's JWT decoder is never invoked.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("stub-realm")
class TenantApiIT extends AbstractTenantAdminIT {

  @TestConfiguration
  static class TestSecurity {
    @Bean
    JwtDecoder jwtDecoder() {
      return token -> {
        throw new UnsupportedOperationException(
            "token decoding is not exercised; jwt() is injected");
      };
    }
  }

  @Autowired MockMvc mvc;
  @Autowired TenantAdminService service;
  @Autowired JdbcTemplate jdbc;

  // --- auth builders ---------------------------------------------------------

  /** A privileged operator token WITH MFA and the given scopes. */
  private static JwtRequestPostProcessor operator(String... scopes) {
    return token(true, "ROLE_tenant-provisioning-operator", scopes);
  }

  private static JwtRequestPostProcessor superAdmin(String... scopes) {
    return token(
        true,
        "ROLE_platform-super-admin",
        scopes,
        "ROLE_tenant-provisioning-operator",
        "ROLE_support-readonly");
  }

  private static JwtRequestPostProcessor readonly() {
    return token(true, "ROLE_support-readonly", new String[] {"tenant:read"});
  }

  private static JwtRequestPostProcessor token(
      boolean mfa, String role, String[] scopes, String... extraRoles) {
    var authorities = new java.util.ArrayList<org.springframework.security.core.GrantedAuthority>();
    authorities.add(new SimpleGrantedAuthority(role));
    for (String r : extraRoles) authorities.add(new SimpleGrantedAuthority(r));
    for (String s : scopes) authorities.add(new SimpleGrantedAuthority("SCOPE_" + s));
    return jwt()
        .jwt(
            j -> j.subject("admin-user").claim("amr", mfa ? List.of("pwd", "otp") : List.of("pwd")))
        .authorities(authorities);
  }

  private UUID provisionTenant(String name) {
    return service.create(new CreateTenant("setup-" + name, name));
  }

  private String state(UUID id) {
    return jdbc.queryForObject(
        "SELECT state FROM catalog.tenant WHERE tenant_id = ?", String.class, id);
  }

  // --- create ----------------------------------------------------------------

  @Test
  void create_returns_201_with_location_and_active_tenant() throws Exception {
    String location =
        mvc.perform(
                post("/v1/tenants")
                    .with(operator("tenant:provision"))
                    .header("Idempotency-Key", "create-201")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"Acme MFB\"}"))
            .andExpect(status().isCreated())
            .andExpect(header().exists("Location"))
            .andExpect(jsonPath("$.state").value("ACTIVE"))
            .andExpect(jsonPath("$.name").value("Acme MFB"))
            .andReturn()
            .getResponse()
            .getHeader("Location");

    assertThat(location).isNotNull();
    UUID id = UUID.fromString(location.substring(location.lastIndexOf('/') + 1));
    assertThat(state(id)).isEqualTo("ACTIVE");
  }

  @Test
  void create_without_mfa_is_forbidden() throws Exception {
    mvc.perform(
            post("/v1/tenants")
                .with(
                    token(
                        false,
                        "ROLE_tenant-provisioning-operator",
                        new String[] {"tenant:provision"}))
                .header("Idempotency-Key", "create-nomfa")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"NoMFA\"}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void create_without_role_or_scope_is_forbidden() throws Exception {
    mvc.perform(
            post("/v1/tenants")
                .with(readonly()) // wrong role + missing tenant:provision scope
                .header("Idempotency-Key", "create-noauthz")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"NoAuthz\"}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void create_without_idempotency_key_is_bad_request() throws Exception {
    mvc.perform(
            post("/v1/tenants")
                .with(operator("tenant:provision"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"NoKey\"}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void create_is_idempotent_on_the_same_key() throws Exception {
    for (int i = 0; i < 2; i++) {
      mvc.perform(
              post("/v1/tenants")
                  .with(operator("tenant:provision"))
                  .header("Idempotency-Key", "create-dup")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"name\":\"Dup Co API\"}"))
          .andExpect(status().is2xxSuccessful());
    }
    Integer count =
        jdbc.queryForObject(
            "SELECT count(*) FROM catalog.tenant WHERE name = 'Dup Co API'", Integer.class);
    assertThat(count).isEqualTo(1);
  }

  // --- reads -----------------------------------------------------------------

  @Test
  void get_returns_detail_with_realm_and_timestamps_and_404_for_unknown() throws Exception {
    UUID id = provisionTenant("Readable Co");

    mvc.perform(get("/v1/tenants/{id}", id).with(readonly()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id.toString()))
        .andExpect(jsonPath("$.state").value("ACTIVE"))
        .andExpect(jsonPath("$.realmName").value("tenant-" + id))
        .andExpect(jsonPath("$.createdAt").exists())
        .andExpect(jsonPath("$.updatedAt").exists());

    mvc.perform(get("/v1/tenants/{id}", UUID.randomUUID()).with(readonly()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.title").exists()); // RFC 7807 problem+json
  }

  @Test
  void stats_returns_open_account_count_and_null_user_count_under_stub_realm() throws Exception {
    UUID id = provisionTenant("Stats Co");
    // Seed the ledger-account projection: two open, one closed.
    seedAccount(id, false);
    seedAccount(id, false);
    seedAccount(id, true);

    mvc.perform(get("/v1/tenants/{id}/stats", id).with(readonly()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.openAccounts").value(2))
        .andExpect(jsonPath("$.realmUsers").doesNotExist()); // null under stub-realm

    mvc.perform(get("/v1/tenants/{id}/stats", UUID.randomUUID()).with(readonly()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.title").exists());
  }

  @Test
  void stats_requires_read_scope() throws Exception {
    UUID id = provisionTenant("Guarded Co");
    mvc.perform(get("/v1/tenants/{id}/stats", id)) // no token
        .andExpect(status().isUnauthorized());
  }

  private void seedAccount(UUID tenantId, boolean closed) {
    jdbc.update(
        "INSERT INTO catalog.tenant_ledger_account (tenant_id, account_id, closed) VALUES (?, ?, ?)",
        tenantId,
        UUID.randomUUID(),
        closed);
  }

  @Test
  void list_returns_a_cursor_page() throws Exception {
    provisionTenant("List A");
    provisionTenant("List B");

    mvc.perform(get("/v1/tenants").param("limit", "1").with(readonly()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isArray())
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.hasMore").value(true))
        .andExpect(jsonPath("$.nextCursor").exists());
  }

  // --- lifecycle -------------------------------------------------------------

  @Test
  void suspend_then_resume_moves_state() throws Exception {
    UUID id = provisionTenant("Lifecycle Co");

    mvc.perform(
            post("/v1/tenants/{id}/suspend", id)
                .with(operator("tenant:suspend"))
                .header("Idempotency-Key", "suspend-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"audit\"}"))
        .andExpect(status().is2xxSuccessful());
    assertThat(state(id)).isEqualTo("SUSPENDED");

    mvc.perform(
            post("/v1/tenants/{id}/resume", id)
                .with(operator("tenant:suspend"))
                .header("Idempotency-Key", "resume-1"))
        .andExpect(status().is2xxSuccessful());
    assertThat(state(id)).isEqualTo("ACTIVE");
  }

  @Test
  void resume_on_active_tenant_is_conflict() throws Exception {
    UUID id = provisionTenant("Conflict Co");

    mvc.perform(
            post("/v1/tenants/{id}/resume", id)
                .with(operator("tenant:suspend"))
                .header("Idempotency-Key", "resume-bad"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.title").exists());
  }

  @Test
  void close_requires_super_admin() throws Exception {
    UUID id = provisionTenant("Closeable Co");

    // operator lacks platform-super-admin -> forbidden
    mvc.perform(
            post("/v1/tenants/{id}/close", id)
                .with(operator("tenant:suspend"))
                .header("Idempotency-Key", "close-forbidden"))
        .andExpect(status().isForbidden());

    // super admin succeeds
    mvc.perform(
            post("/v1/tenants/{id}/close", id)
                .with(superAdmin("tenant:suspend"))
                .header("Idempotency-Key", "close-ok")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"offboarding\"}"))
        .andExpect(status().is2xxSuccessful());
    assertThat(state(id)).isEqualTo("CLOSED");
  }

  // --- audit -----------------------------------------------------------------

  @Test
  void privileged_calls_write_an_audit_row() throws Exception {
    mvc.perform(
            post("/v1/tenants")
                .with(operator("tenant:provision"))
                .header("Idempotency-Key", "audit-create")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Audited Co\"}"))
        .andExpect(status().isCreated());

    Integer audits =
        jdbc.queryForObject(
            "SELECT count(*) FROM catalog.audit_log WHERE actor = 'admin-user' AND action = 'tenant.create'",
            Integer.class);
    assertThat(audits).isGreaterThanOrEqualTo(1);
  }
}
