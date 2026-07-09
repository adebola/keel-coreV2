package io.factorialsystems.keel.ledger.internal.persistence;

import java.math.BigInteger;
import java.util.UUID;
import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * ledger_balance access. {@link #lockByAccountId} is the serialisation point of the posting engine
 * (FR-2.8.3): ONE row per statement, called in ascending account-id order by the engine - an
 * IN-list FOR UPDATE locks in plan order, not sort order, so it must never be used here.
 */
@Mapper
public interface LedgerBalanceMapper {

  @Insert(
      """
      INSERT INTO ledger_balance (account_id, asset_code)
      VALUES (#{accountId}, #{assetCode})
      """)
  void insert(@Param("accountId") UUID accountId, @Param("assetCode") String assetCode);

  @Select(
      """
      SELECT account_id, asset_code, posted_minor, hold_minor, last_sequence, version
      FROM ledger_balance WHERE account_id = #{accountId} FOR UPDATE
      """)
  @ConstructorArgs({
    @Arg(column = "account_id", javaType = UUID.class),
    @Arg(column = "asset_code", javaType = String.class),
    @Arg(column = "posted_minor", javaType = BigInteger.class),
    @Arg(column = "hold_minor", javaType = BigInteger.class),
    @Arg(column = "last_sequence", javaType = long.class),
    @Arg(column = "version", javaType = long.class)
  })
  BalanceRow lockByAccountId(@Param("accountId") UUID accountId);

  @Select(
      """
      SELECT account_id, asset_code, posted_minor, hold_minor, last_sequence, version
      FROM ledger_balance WHERE account_id = #{accountId}
      """)
  @ConstructorArgs({
    @Arg(column = "account_id", javaType = UUID.class),
    @Arg(column = "asset_code", javaType = String.class),
    @Arg(column = "posted_minor", javaType = BigInteger.class),
    @Arg(column = "hold_minor", javaType = BigInteger.class),
    @Arg(column = "last_sequence", javaType = long.class),
    @Arg(column = "version", javaType = long.class)
  })
  BalanceRow findByAccountId(@Param("accountId") UUID accountId);

  /** Writes the new posted balance and sequence allocated under the row lock. */
  @Update(
      """
      UPDATE ledger_balance
      SET posted_minor = #{postedMinor}, last_sequence = #{lastSequence},
          version = version + 1, updated_at = now()
      WHERE account_id = #{accountId}
      """)
  int applyPosting(
      @Param("accountId") UUID accountId,
      @Param("postedMinor") BigInteger postedMinor,
      @Param("lastSequence") long lastSequence);

  /** Adjusts the live-hold total (positive on place, negative on release/capture). */
  @Update(
      """
      UPDATE ledger_balance
      SET hold_minor = hold_minor + #{deltaMinor}, version = version + 1, updated_at = now()
      WHERE account_id = #{accountId}
      """)
  int applyHoldDelta(
      @Param("accountId") UUID accountId, @Param("deltaMinor") BigInteger deltaMinor);
}
