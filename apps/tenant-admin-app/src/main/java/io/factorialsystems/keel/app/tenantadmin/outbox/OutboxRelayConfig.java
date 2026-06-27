package io.factorialsystems.keel.app.tenantadmin.outbox;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Enables the {@code @Scheduled} outbox relay; active only under the {@code relay} profile. */
@Configuration
@Profile("relay")
@EnableScheduling
class OutboxRelayConfig {}
