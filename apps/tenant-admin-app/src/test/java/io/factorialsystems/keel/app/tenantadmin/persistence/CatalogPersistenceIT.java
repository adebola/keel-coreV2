package io.factorialsystems.keel.app.tenantadmin.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.factorialsystems.keel.events.EventEnvelope;
import io.factorialsystems.keel.events.outbox.OutboxRecord;
import io.factorialsystems.keel.tenant.TenantState;
import io.factorialsystems.keel.tenant.event.TenantCreated;
import io.factorialsystems.keel.tenant.internal.persistence.AuditLogMapper;
import io.factorialsystems.keel.tenant.internal.persistence.IdempotencyKeyMapper;
import io.factorialsystems.keel.tenant.internal.persistence.OutboxMapper;
import io.factorialsystems.keel.tenant.internal.persistence.ProvisioningJobMapper;
import io.factorialsystems.keel.tenant.internal.persistence.ProvisioningJobRow;
import io.factorialsystems.keel.tenant.internal.persistence.TenantMapper;
import io.factorialsystems.keel.tenant.internal.persistence.TenantRow;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Validates the catalog migrations and every MyBatis mapper against a real Postgres. Built without
 * a Spring context (no security/web startup) - it exercises persistence correctness only; the
 * Spring wiring is integration-tested from the saga (Phase 2) and the API (Phase 5).
 */
@Testcontainers
class CatalogPersistenceIT {

  @Container
  static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");

  static SqlSessionFactory factory;

  @BeforeAll
  static void migrateAndWireMyBatis() {
    Flyway.configure()
        .dataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword())
        .schemas("catalog")
        .defaultSchema("catalog")
        .createSchemas(true)
        .locations("classpath:db/migration/catalog")
        .load()
        .migrate();

    PGSimpleDataSource ds = new PGSimpleDataSource();
    ds.setUrl(PG.getJdbcUrl());
    ds.setUser(PG.getUsername());
    ds.setPassword(PG.getPassword());
    ds.setCurrentSchema("catalog");

    Configuration cfg = new Configuration(new Environment("it", new JdbcTransactionFactory(), ds));
    cfg.setMapUnderscoreToCamelCase(true);
    cfg.getTypeHandlerRegistry().register("io.factorialsystems.keel.persistence");
    cfg.addMapper(TenantMapper.class);
    cfg.addMapper(ProvisioningJobMapper.class);
    cfg.addMapper(OutboxMapper.class);
    cfg.addMapper(AuditLogMapper.class);
    cfg.addMapper(IdempotencyKeyMapper.class);
    factory = new SqlSessionFactoryBuilder().build(cfg);
  }

  @Test
  void tenant_insert_find_and_activate_round_trip() {
    UUID id = UUID.randomUUID();
    try (SqlSession s = factory.openSession(true)) {
      TenantMapper tenants = s.getMapper(TenantMapper.class);

      tenants.insert(id, "Acme MFB", "tenant_acme", TenantState.PROVISIONING);

      TenantRow created = tenants.findById(id);
      assertThat(created.tenantId()).isEqualTo(id);
      assertThat(created.name()).isEqualTo("Acme MFB");
      assertThat(created.schemaName()).isEqualTo("tenant_acme");
      assertThat(created.state()).isEqualTo(TenantState.PROVISIONING);
      assertThat(created.issuerUri()).isNull();
      assertThat(created.createdAt()).isNotNull();

      tenants.setIssuerAndState(id, "http://kc/realms/tenant-acme", TenantState.ACTIVE);
      TenantRow active = tenants.findById(id);
      assertThat(active.state()).isEqualTo(TenantState.ACTIVE);
      assertThat(active.issuerUri()).isEqualTo("http://kc/realms/tenant-acme");
    }
  }

  @Test
  void list_paginates_by_cursor() {
    try (SqlSession s = factory.openSession(true)) {
      TenantMapper tenants = s.getMapper(TenantMapper.class);
      tenants.insert(UUID.randomUUID(), "T1", "tenant_t1_" + UUID.randomUUID(), TenantState.ACTIVE);
      tenants.insert(UUID.randomUUID(), "T2", "tenant_t2_" + UUID.randomUUID(), TenantState.ACTIVE);

      List<TenantRow> firstPage = tenants.list(null, 1);
      assertThat(firstPage).hasSize(1);
      UUID cursor = firstPage.get(0).tenantId();

      // Keyset semantics use Postgres uuid ordering (unsigned), which differs from Java
      // UUID.compareTo (signed) - so assert the cursor is excluded, not a Java-side ordering.
      List<TenantRow> nextPage = tenants.list(cursor, 50);
      assertThat(nextPage).isNotEmpty();
      assertThat(nextPage).noneMatch(r -> r.tenantId().equals(cursor));
    }
  }

  @Test
  void provisioning_job_tracks_steps_with_jsonb_detail() {
    UUID tenantId = UUID.randomUUID();
    UUID jobId = UUID.randomUUID();
    try (SqlSession s = factory.openSession(true)) {
      s.getMapper(TenantMapper.class)
          .insert(tenantId, "Job Co", "tenant_job_" + UUID.randomUUID(), TenantState.PROVISIONING);
      ProvisioningJobMapper jobs = s.getMapper(ProvisioningJobMapper.class);

      jobs.insert(jobId, tenantId, "REGISTRY_WRITE", "RUNNING", "{\"attempt\":1}");
      jobs.updateStatus(jobId, "COMPLETED", "{\"attempt\":1,\"ms\":12}");

      List<ProvisioningJobRow> rows = jobs.findByTenant(tenantId);
      assertThat(rows).hasSize(1);
      assertThat(rows.get(0).status()).isEqualTo("COMPLETED");
      assertThat(rows.get(0).detail()).contains("\"ms\": 12", "\"attempt\": 1");
    }
  }

  @Test
  void outbox_stores_serialized_event_envelope() throws Exception {
    JsonMapper json = JsonMapper.builder().addModule(new JavaTimeModule()).build();
    UUID tenantId = UUID.randomUUID();
    EventEnvelope<TenantCreated> envelope =
        new EventEnvelope<>(
            UUID.randomUUID(),
            tenantId.toString(),
            TenantCreated.TYPE,
            TenantCreated.VERSION,
            Instant.now(),
            null,
            null,
            1L,
            new TenantCreated(tenantId, "Acme MFB", "tenant_acme"));
    String payload = json.writeValueAsString(envelope);

    UUID outboxId = UUID.randomUUID();
    try (SqlSession s = factory.openSession(true)) {
      s.getMapper(OutboxMapper.class)
          .insert(
              new OutboxRecord(
                  outboxId,
                  envelope.eventId(),
                  "keel.control.tenant",
                  payload,
                  Instant.now(),
                  null));
    }

    Integer count = countWhere("SELECT count(*) FROM catalog.outbox WHERE id = '" + outboxId + "'");
    assertThat(count).isEqualTo(1);
    String stored =
        selectString("SELECT payload_json::text FROM catalog.outbox WHERE id = '" + outboxId + "'");
    assertThat(stored).contains("tenant.created").contains("tenant_acme");
  }

  @Test
  void idempotency_keys_store_and_return_outcome() {
    try (SqlSession s = factory.openSession(true)) {
      IdempotencyKeyMapper keys = s.getMapper(IdempotencyKeyMapper.class);
      keys.insert("key-123", "hashA", "tenant-id-result");

      assertThat(keys.findOutcome("key-123", "hashA")).isEqualTo("tenant-id-result");
      assertThat(keys.findOutcome("key-123", "different-hash")).isNull();
    }
  }

  private static Integer countWhere(String sql) {
    return queryInt(sql);
  }

  private static Integer queryInt(String sql) {
    try (var c = PG.createConnection("");
        var st = c.createStatement();
        var rs = st.executeQuery(sql)) {
      rs.next();
      return rs.getInt(1);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static String selectString(String sql) {
    try (var c = PG.createConnection("");
        var st = c.createStatement();
        var rs = st.executeQuery(sql)) {
      rs.next();
      return rs.getString(1);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
