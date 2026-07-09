package io.factorialsystems.keel.ledger.internal.persistence;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;

/**
 * Append into the per-tenant event store (FR-2.3.1). Insert-only by design; the database trigger
 * makes any other statement fail. The store {@code sequence} (identity) is returned into the row
 * holder via generated keys.
 */
@Mapper
public interface LedgerEventMapper {

  @Insert(
      """
      INSERT INTO ledger_event
        (event_id, type, version, occurred_at, correlation_id, causation_id, payload, hash)
      VALUES (#{eventId}, #{type}, #{version}, #{occurredAt}, #{correlationId}, #{causationId},
              #{payload, jdbcType=OTHER, typeHandler=io.factorialsystems.keel.persistence.JsonbTypeHandler},
              #{hash})
      """)
  @Options(useGeneratedKeys = true, keyProperty = "sequence", keyColumn = "sequence")
  void insert(EventRow row);
}
