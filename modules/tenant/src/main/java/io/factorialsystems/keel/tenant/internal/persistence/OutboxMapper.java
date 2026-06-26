package io.factorialsystems.keel.tenant.internal.persistence;

import io.factorialsystems.keel.events.outbox.OutboxRecord;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

/** Appends to {@code catalog.outbox} in the same transaction as the registry change (ADR-0001). */
@Mapper
public interface OutboxMapper {

  @Insert(
      """
      INSERT INTO outbox (id, event_id, topic, payload_json, created_at, sent_at)
      VALUES (#{id}, #{eventId}, #{topic},
              #{payloadJson, jdbcType=OTHER, typeHandler=io.factorialsystems.keel.persistence.JsonbTypeHandler},
              #{createdAt}, #{sentAt})
      """)
  void insert(OutboxRecord record);
}
