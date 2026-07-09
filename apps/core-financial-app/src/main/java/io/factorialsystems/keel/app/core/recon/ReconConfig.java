package io.factorialsystems.keel.app.core.recon;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables the scheduled reconciliation jobs; active only under the {@code recon} profile so API
 * pods don't run them.
 */
@Configuration
@Profile("recon")
@EnableScheduling
class ReconConfig {}
