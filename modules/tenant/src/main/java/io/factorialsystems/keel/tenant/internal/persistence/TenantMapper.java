package io.factorialsystems.keel.tenant.internal.persistence;

import io.factorialsystems.keel.tenant.TenantState;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.ResultMap;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** Registry access for {@code catalog.tenant}. Tables are unqualified (search_path = catalog). */
@Mapper
public interface TenantMapper {

  @Insert(
      """
      INSERT INTO tenant (tenant_id, name, schema_name, state)
      VALUES (#{tenantId}, #{name}, #{schemaName}, #{state})
      """)
  void insert(
      @Param("tenantId") UUID tenantId,
      @Param("name") String name,
      @Param("schemaName") String schemaName,
      @Param("state") TenantState state);

  /**
   * Idempotent registry write for a resumable saga: inserts the PROVISIONING row only if absent.
   * Returns 1 on insert, 0 if the row already exists (a retry of the same tenant id).
   */
  @Insert(
      """
      INSERT INTO tenant (tenant_id, name, schema_name, state)
      VALUES (#{tenantId}, #{name}, #{schemaName}, #{state})
      ON CONFLICT (tenant_id) DO NOTHING
      """)
  int insertIfAbsent(
      @Param("tenantId") UUID tenantId,
      @Param("name") String name,
      @Param("schemaName") String schemaName,
      @Param("state") TenantState state);

  @Select("SELECT * FROM tenant WHERE tenant_id = #{tenantId}")
  @Results(
      id = "tenantRow",
      value = {})
  @ConstructorArgs({
    @Arg(column = "tenant_id", javaType = UUID.class),
    @Arg(column = "name", javaType = String.class),
    @Arg(column = "schema_name", javaType = String.class),
    @Arg(column = "issuer_uri", javaType = String.class),
    @Arg(column = "state", javaType = TenantState.class),
    @Arg(column = "created_at", javaType = java.time.Instant.class),
    @Arg(column = "updated_at", javaType = java.time.Instant.class)
  })
  TenantRow findById(@Param("tenantId") UUID tenantId);

  /**
   * Keyset pagination by tenant_id; pass null cursor for the first page. The {@code ::uuid} casts
   * give Postgres a type for the bind parameter (a bare {@code $1 IS NULL} cannot be
   * type-inferred).
   */
  @Select(
      """
      SELECT * FROM tenant
      WHERE (#{cursor,jdbcType=OTHER}::uuid IS NULL OR tenant_id > #{cursor,jdbcType=OTHER}::uuid)
      ORDER BY tenant_id
      LIMIT #{limit}
      """)
  @ResultMap("tenantRow")
  List<TenantRow> list(@Param("cursor") UUID cursor, @Param("limit") int limit);

  @Update("UPDATE tenant SET state = #{state}, updated_at = now() WHERE tenant_id = #{tenantId}")
  int updateState(@Param("tenantId") UUID tenantId, @Param("state") TenantState state);

  /** Activation step: pin the realm issuer and move to the given state in one update. */
  @Update(
      """
      UPDATE tenant SET issuer_uri = #{issuerUri}, state = #{state}, updated_at = now()
      WHERE tenant_id = #{tenantId}
      """)
  int setIssuerAndState(
      @Param("tenantId") UUID tenantId,
      @Param("issuerUri") String issuerUri,
      @Param("state") TenantState state);
}
