package io.factorialsystems.keel.ledger.internal.persistence;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** Data-plane idempotency over the tenant schema's {@code idempotency_keys} (ADR-0004). */
@Mapper
public interface TenantIdempotencyKeyMapper {

  @Select(
      "SELECT outcome FROM idempotency_keys WHERE key = #{key} AND request_hash = #{requestHash}")
  String findOutcome(@Param("key") String key, @Param("requestHash") String requestHash);

  @Insert(
      """
      INSERT INTO idempotency_keys (key, request_hash, outcome)
      VALUES (#{key}, #{requestHash}, #{outcome})
      """)
  void insert(
      @Param("key") String key,
      @Param("requestHash") String requestHash,
      @Param("outcome") String outcome);

  /** Reserve a key only if absent; 1 on insert, 0 if the key already exists. */
  @Insert(
      """
      INSERT INTO idempotency_keys (key, request_hash, outcome)
      VALUES (#{key}, #{requestHash}, #{outcome})
      ON CONFLICT (key) DO NOTHING
      """)
  int insertIfAbsent(
      @Param("key") String key,
      @Param("requestHash") String requestHash,
      @Param("outcome") String outcome);
}
