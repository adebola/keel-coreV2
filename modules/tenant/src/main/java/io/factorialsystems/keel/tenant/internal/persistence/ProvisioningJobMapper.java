package io.factorialsystems.keel.tenant.internal.persistence;

import io.factorialsystems.keel.persistence.JsonbTypeHandler;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** Saga-step tracking for {@code catalog.provisioning_job}. */
@Mapper
public interface ProvisioningJobMapper {

  @Insert(
      """
      INSERT INTO provisioning_job (job_id, tenant_id, step, status, detail)
      VALUES (#{jobId}, #{tenantId}, #{step}, #{status},
              #{detail, jdbcType=OTHER, typeHandler=io.factorialsystems.keel.persistence.JsonbTypeHandler})
      """)
  void insert(
      @Param("jobId") UUID jobId,
      @Param("tenantId") UUID tenantId,
      @Param("step") String step,
      @Param("status") String status,
      @Param("detail") String detail);

  @org.apache.ibatis.annotations.Update(
      """
      UPDATE provisioning_job
      SET status = #{status},
          detail = #{detail, jdbcType=OTHER, typeHandler=io.factorialsystems.keel.persistence.JsonbTypeHandler},
          updated_at = now()
      WHERE job_id = #{jobId}
      """)
  int updateStatus(
      @Param("jobId") UUID jobId, @Param("status") String status, @Param("detail") String detail);

  @Select("SELECT * FROM provisioning_job WHERE tenant_id = #{tenantId} ORDER BY updated_at")
  @ConstructorArgs({
    @Arg(column = "job_id", javaType = UUID.class),
    @Arg(column = "tenant_id", javaType = UUID.class),
    @Arg(column = "step", javaType = String.class),
    @Arg(column = "status", javaType = String.class),
    @Arg(column = "detail", javaType = String.class, typeHandler = JsonbTypeHandler.class),
    @Arg(column = "updated_at", javaType = java.time.Instant.class)
  })
  List<ProvisioningJobRow> findByTenant(@Param("tenantId") UUID tenantId);
}
