package io.factorialsystems.keel.tenant.internal.persistence;

import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** Append-only authorization/audit trail {@code catalog.audit_log} (FR-1.2.6). */
@Mapper
public interface AuditLogMapper {

  @Insert(
      """
      INSERT INTO audit_log (id, actor, tenant_id, action, outcome, ip, detail)
      VALUES (#{id}, #{actor}, #{tenantId}, #{action}, #{outcome}, #{ip},
              #{detail, jdbcType=OTHER, typeHandler=io.factorialsystems.keel.persistence.JsonbTypeHandler})
      """)
  void insert(
      @Param("id") UUID id,
      @Param("actor") String actor,
      @Param("tenantId") UUID tenantId,
      @Param("action") String action,
      @Param("outcome") String outcome,
      @Param("ip") String ip,
      @Param("detail") String detail);
}
