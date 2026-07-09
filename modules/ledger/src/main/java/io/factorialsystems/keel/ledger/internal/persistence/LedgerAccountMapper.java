package io.factorialsystems.keel.ledger.internal.persistence;

import java.math.BigInteger;
import java.time.Instant;
import java.util.UUID;
import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** ledger_account access. Tables unqualified: search_path pins the tenant schema (ADR-0003). */
@Mapper
public interface LedgerAccountMapper {

  @Insert(
      """
      INSERT INTO ledger_account
        (account_id, display_number, classification, asset_code, normal_side, state,
         overdraft_floor_minor)
      VALUES (#{accountId}, #{displayNumber}, #{classification}, #{assetCode}, #{normalSide},
              'OPEN', #{overdraftFloorMinor})
      """)
  void insert(
      @Param("accountId") UUID accountId,
      @Param("displayNumber") String displayNumber,
      @Param("classification") String classification,
      @Param("assetCode") String assetCode,
      @Param("normalSide") String normalSide,
      @Param("overdraftFloorMinor") BigInteger overdraftFloorMinor);

  @Select(
      """
      SELECT a.account_id, a.display_number, a.classification, a.asset_code,
             s.asset_class, s.scale, a.normal_side, a.state, a.overdraft_floor_minor, a.created_at
      FROM ledger_account a JOIN ledger_asset s ON s.code = a.asset_code
      WHERE a.account_id = #{accountId}
      """)
  @ConstructorArgs({
    @Arg(column = "account_id", javaType = UUID.class),
    @Arg(column = "display_number", javaType = String.class),
    @Arg(column = "classification", javaType = String.class),
    @Arg(column = "asset_code", javaType = String.class),
    @Arg(column = "asset_class", javaType = String.class),
    @Arg(column = "scale", javaType = int.class),
    @Arg(column = "normal_side", javaType = String.class),
    @Arg(column = "state", javaType = String.class),
    @Arg(column = "overdraft_floor_minor", javaType = BigInteger.class),
    @Arg(column = "created_at", javaType = Instant.class)
  })
  AccountRow findById(@Param("accountId") UUID accountId);

  /** Compare-and-set state transition; 0 rows means the account was not in {@code from}. */
  @Update(
      """
      UPDATE ledger_account SET state = #{to}, updated_at = now()
      WHERE account_id = #{accountId} AND state = #{from}
      """)
  int updateState(
      @Param("accountId") UUID accountId, @Param("from") String from, @Param("to") String to);

  @Select("SELECT state FROM ledger_account WHERE account_id = #{accountId}")
  String findState(@Param("accountId") UUID accountId);
}
