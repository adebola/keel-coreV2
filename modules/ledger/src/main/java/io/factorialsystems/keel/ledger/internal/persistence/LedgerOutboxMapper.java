package io.factorialsystems.keel.ledger.internal.persistence;

import io.factorialsystems.keel.events.outbox.OutboxRecord;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

/** Appends to the tenant schema's {@code outbox} in the posting transaction (ADR-0001). */
@Mapper
public interface LedgerOutboxMapper {

  @Insert(
      """
      INSERT INTO outbox (id, event_id, topic, payload_json, created_at, sent_at)
      VALUES (#{id}, #{eventId}, #{topic},
              #{payloadJson, jdbcType=OTHER, typeHandler=io.factorialsystems.keel.persistence.JsonbTypeHandler},
              #{createdAt}, #{sentAt})
      """)
  void insert(OutboxRecord record);
}
