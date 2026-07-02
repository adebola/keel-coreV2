package io.factorialsystems.keel.tenant.internal;

import io.factorialsystems.keel.events.DomainEvent;
import io.factorialsystems.keel.events.EventEnvelope;
import io.factorialsystems.keel.events.EventPublisher;
import io.factorialsystems.keel.tenant.TenantState;
import io.factorialsystems.keel.tenant.event.TenantClosed;
import io.factorialsystems.keel.tenant.event.TenantResumed;
import io.factorialsystems.keel.tenant.event.TenantSuspended;
import io.factorialsystems.keel.tenant.exceptions.IllegalTenantTransitionException;
import io.factorialsystems.keel.tenant.exceptions.TenantNotFoundException;
import io.factorialsystems.keel.tenant.internal.persistence.TenantMapper;
import io.factorialsystems.keel.tenant.internal.persistence.TenantRow;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tenant lifecycle state machine: suspend / resume / close. Each transition validates the source
 * state, updates the registry, and appends its event to the outbox in ONE transaction (ADR-0001).
 * Suspension takes effect immediately at the data plane, whose auth resolver re-checks the registry
 * every request.
 */
@Component
class TenantLifecycle {

  private static final Logger log = LoggerFactory.getLogger(TenantLifecycle.class);
  private final TenantMapper tenants;
  private final EventPublisher events;
  private final TransactionTemplate tx;

  TenantLifecycle(
      TenantMapper tenants, EventPublisher events, PlatformTransactionManager txManager) {
    this.tenants = tenants;
    this.events = events;
    this.tx = new TransactionTemplate(txManager);
  }

  void suspend(UUID tenantId, String reason) {
    transition(
        tenantId,
        "suspend",
        EnumSet.of(TenantState.ACTIVE),
        TenantState.SUSPENDED,
        new TenantSuspended(tenantId, reason),
        TenantSuspended.TYPE,
        TenantSuspended.VERSION);
  }

  void resume(UUID tenantId) {
    transition(
        tenantId,
        "resume",
        EnumSet.of(TenantState.SUSPENDED),
        TenantState.ACTIVE,
        new TenantResumed(tenantId),
        TenantResumed.TYPE,
        TenantResumed.VERSION);
  }

  void close(UUID tenantId, String reason) {
    transition(
        tenantId,
        "close",
        EnumSet.of(TenantState.ACTIVE, TenantState.SUSPENDED),
        TenantState.CLOSED,
        new TenantClosed(tenantId, reason),
        TenantClosed.TYPE,
        TenantClosed.VERSION);
  }

  private void transition(
      UUID tenantId,
      String action,
      Set<TenantState> allowedFrom,
      TenantState to,
      DomainEvent event,
      String type,
      int version) {

    tx.executeWithoutResult(
        s -> {
          TenantRow row = tenants.findById(tenantId);

          if (row == null) {
            log.error("Tenant not found for tenantId: {}", tenantId);
            throw new TenantNotFoundException(tenantId);
          }

          if (!allowedFrom.contains(row.state())) {
            log.error("Illegal transition from {} to {}", row.state(), action);
            throw new IllegalTenantTransitionException(row.state(), action);
          }

          int updated = tenants.updateState(tenantId, to);

          if (updated == 0) {
            log.error("Failed to update tenant state for tenantId: {}", tenantId);
          }

          events.publish(envelope(tenantId, event, type, version));
        });
  }

  private static EventEnvelope<DomainEvent> envelope(
      UUID tenantId, DomainEvent event, String type, int version) {
    return new EventEnvelope<>(
        UUID.randomUUID(),
        tenantId.toString(),
        type,
        version,
        Instant.now(),
        null,
        null,
        1L,
        event);
  }
}
