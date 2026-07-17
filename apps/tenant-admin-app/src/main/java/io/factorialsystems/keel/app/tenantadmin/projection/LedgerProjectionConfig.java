package io.factorialsystems.keel.app.tenantadmin.projection;

import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;

/**
 * Kafka consumer wiring for the ledger-account projection; active only under the {@code projection}
 * profile so plain and test contexts start no listener. The consumer factory is built explicitly
 * from properties (not Boot's KafkaProperties) to stay independent of autoconfig API shape.
 * Auto-commit is fine because the projection upsert is idempotent (at-least-once safe).
 */
@Configuration
@Profile("projection")
@EnableKafka
class LedgerProjectionConfig {

  @Bean
  ConsumerFactory<String, String> ledgerProjectionConsumerFactory(
      @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers,
      @Value("${spring.kafka.consumer.group-id:keel-tenant-projection}") String groupId,
      @Value("${spring.kafka.consumer.auto-offset-reset:earliest}") String autoOffsetReset) {
    Map<String, Object> config = new HashMap<>();
    config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
    config.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
    config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, autoOffsetReset);
    config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, true);
    return new DefaultKafkaConsumerFactory<>(
        config, new StringDeserializer(), new StringDeserializer());
  }

  @Bean
  ConcurrentKafkaListenerContainerFactory<String, String> ledgerProjectionListenerFactory(
      ConsumerFactory<String, String> ledgerProjectionConsumerFactory) {
    ConcurrentKafkaListenerContainerFactory<String, String> factory =
        new ConcurrentKafkaListenerContainerFactory<>();
    factory.setConsumerFactory(ledgerProjectionConsumerFactory);
    return factory;
  }
}
