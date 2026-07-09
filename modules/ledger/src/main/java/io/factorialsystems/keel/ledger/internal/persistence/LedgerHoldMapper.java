package io.factorialsystems.keel.ledger.internal.persistence;

import java.math.BigInteger;
import java.time.Instant;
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

/**
 * ledger_hold access. Transitions are guarded UPDATEs on {@code state = 'PLACED'} - a lost race
 * returns 0 rows and the service re-reads to name the exact conflict. Lock order everywhere:
 * balance row first, hold row second.
 */
@Mapper
public interface LedgerHoldMapper {

  @Insert(
      """
      INSERT INTO ledger_hold
        (hold_id, account_id, amount_minor, asset_code, state, reason, correlation_id, placed_at)
      VALUES (#{holdId}, #{accountId}, #{amountMinor}, #{assetCode}, 'PLACED', #{reason},
              #{correlationId}, #{placedAt})
      """)
  void insert(HoldRow row);

  @Select(
      """
      SELECT hold_id, account_id, amount_minor, asset_code, state, reason, correlation_id, placed_at
      FROM ledger_hold WHERE hold_id = #{holdId}
      """)
  @Results(
      id = "holdRow",
      value = {})
  @ConstructorArgs({
    @Arg(column = "hold_id", javaType = UUID.class),
    @Arg(column = "account_id", javaType = UUID.class),
    @Arg(column = "amount_minor", javaType = BigInteger.class),
    @Arg(column = "asset_code", javaType = String.class),
    @Arg(column = "state", javaType = String.class),
    @Arg(column = "reason", javaType = String.class),
    @Arg(column = "correlation_id", javaType = UUID.class),
    @Arg(column = "placed_at", javaType = Instant.class)
  })
  HoldRow findById(@Param("holdId") UUID holdId);

  @Select(
      """
      SELECT hold_id, account_id, amount_minor, asset_code, state, reason, correlation_id, placed_at
      FROM ledger_hold WHERE hold_id = #{holdId} FOR UPDATE
      """)
  @ResultMap("holdRow")
  HoldRow lockById(@Param("holdId") UUID holdId);

  @Update(
      """
      UPDATE ledger_hold SET state = 'RELEASED', released_at = now()
      WHERE hold_id = #{holdId} AND state = 'PLACED'
      """)
  int markReleased(@Param("holdId") UUID holdId);

  @Update(
      """
      UPDATE ledger_hold
      SET state = 'CAPTURED', captured_at = now(), capture_journal_id = #{captureJournalId}
      WHERE hold_id = #{holdId} AND state = 'PLACED'
      """)
  int markCaptured(@Param("holdId") UUID holdId, @Param("captureJournalId") UUID captureJournalId);
}
