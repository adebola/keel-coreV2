package io.factorialsystems.keel.ledger.internal.persistence;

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

/** ledger_journal access. Append-only: inserts and reads, no update path exists. */
@Mapper
public interface LedgerJournalMapper {

  @Insert(
      """
      INSERT INTO ledger_journal
        (journal_id, correlation_id, reverses, posted_event_id, description, posted_at, hash)
      VALUES (#{journalId}, #{correlationId}, #{reverses}, #{postedEventId}, #{description},
              #{postedAt}, #{hash})
      """)
  void insert(JournalRow row);

  @Select(
      """
      SELECT journal_id, correlation_id, reverses, posted_event_id, description, posted_at, hash
      FROM ledger_journal WHERE journal_id = #{journalId}
      """)
  @Results(
      id = "journalRow",
      value = {})
  @ConstructorArgs({
    @Arg(column = "journal_id", javaType = UUID.class),
    @Arg(column = "correlation_id", javaType = UUID.class),
    @Arg(column = "reverses", javaType = UUID.class),
    @Arg(column = "posted_event_id", javaType = UUID.class),
    @Arg(column = "description", javaType = String.class),
    @Arg(column = "posted_at", javaType = Instant.class),
    @Arg(column = "hash", javaType = String.class)
  })
  JournalRow findById(@Param("journalId") UUID journalId);

  /** The journal that reversed {@code journalId}, if any (unique by partial index). */
  @Select(
      """
      SELECT journal_id, correlation_id, reverses, posted_event_id, description, posted_at, hash
      FROM ledger_journal WHERE reverses = #{journalId}
      """)
  @ResultMap("journalRow")
  JournalRow findReversalOf(@Param("journalId") UUID journalId);
}
