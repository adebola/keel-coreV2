package io.factorialsystems.keel.ledger.internal.persistence;

import java.math.BigInteger;
import java.time.Instant;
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

/** ledger_posting access. Append-only. */
@Mapper
public interface LedgerPostingMapper {

  @Insert(
      """
      INSERT INTO ledger_posting
        (posting_id, journal_id, account_id, direction, amount_minor, asset_code,
         balance_after, sequence, posted_at)
      VALUES (#{postingId}, #{journalId}, #{accountId}, #{direction}, #{amountMinor},
              #{assetCode}, #{balanceAfter}, #{sequence}, #{postedAt})
      """)
  void insert(PostingRow row);

  @Select(
      """
      SELECT posting_id, journal_id, account_id, direction, amount_minor, asset_code,
             balance_after, sequence, posted_at
      FROM ledger_posting WHERE journal_id = #{journalId}
      ORDER BY posting_id
      """)
  @Results(
      id = "postingRow",
      value = {})
  @ConstructorArgs({
    @Arg(column = "posting_id", javaType = UUID.class),
    @Arg(column = "journal_id", javaType = UUID.class),
    @Arg(column = "account_id", javaType = UUID.class),
    @Arg(column = "direction", javaType = String.class),
    @Arg(column = "amount_minor", javaType = BigInteger.class),
    @Arg(column = "asset_code", javaType = String.class),
    @Arg(column = "balance_after", javaType = BigInteger.class),
    @Arg(column = "sequence", javaType = long.class),
    @Arg(column = "posted_at", javaType = Instant.class)
  })
  List<PostingRow> findByJournal(@Param("journalId") UUID journalId);

  /**
   * Keyset page, newest first (ADR-0006: cursor, never offset). {@code beforeSequence} is null for
   * the first page. Fetch limit+1 rows in the caller to compute hasMore.
   */
  @Select(
      """
      SELECT p.posting_id, p.journal_id, p.account_id, p.direction, p.amount_minor, p.asset_code,
             p.balance_after, p.sequence, p.posted_at
      FROM ledger_posting p
      WHERE p.account_id = #{accountId}
        AND (#{beforeSequence,jdbcType=BIGINT}::bigint IS NULL
             OR p.sequence < #{beforeSequence,jdbcType=BIGINT}::bigint)
      ORDER BY p.sequence DESC
      LIMIT #{limit}
      """)
  @ResultMap("postingRow")
  List<PostingRow> statementPage(
      @Param("accountId") UUID accountId,
      @Param("beforeSequence") Long beforeSequence,
      @Param("limit") int limit);

  /**
   * Point-in-time posted balance: fold of the account's postings up to {@code asOf} (FR-2.9.1),
   * signed by direction vs normal side (FR-2.2.4).
   */
  @Select(
      """
      SELECT COALESCE(SUM(CASE WHEN p.direction = a.normal_side THEN p.amount_minor
                               ELSE -p.amount_minor END), 0)
      FROM ledger_posting p JOIN ledger_account a ON a.account_id = p.account_id
      WHERE p.account_id = #{accountId} AND p.posted_at <= #{asOf}
      """)
  BigInteger foldAsOf(@Param("accountId") UUID accountId, @Param("asOf") Instant asOf);

  /** Latest balance witness for the tripwire (FR-2.9.3); null if the account has no postings. */
  @Select(
      """
      SELECT balance_after FROM ledger_posting
      WHERE account_id = #{accountId} ORDER BY sequence DESC LIMIT 1
      """)
  BigInteger latestBalanceAfter(@Param("accountId") UUID accountId);
}
