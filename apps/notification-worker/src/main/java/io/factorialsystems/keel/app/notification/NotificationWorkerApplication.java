package io.factorialsystems.keel.app.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Webhook delivery worker. Consumes domain events off Redpanda and delivers them to tenants
 * (at-least-once, dedupe on eventId). Deliberately OFF the request path so a slow tenant endpoint
 * can never block the ledger.
 */
@SpringBootApplication(scanBasePackages = "io.factorialsystems.keel")
public class NotificationWorkerApplication {
  public static void main(String[] args) {
    SpringApplication.run(NotificationWorkerApplication.class, args);
  }
}
