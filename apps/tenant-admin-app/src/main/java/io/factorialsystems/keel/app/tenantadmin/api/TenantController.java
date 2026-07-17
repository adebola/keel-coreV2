package io.factorialsystems.keel.app.tenantadmin.api;

import io.factorialsystems.keel.api.PageResponse;
import io.factorialsystems.keel.api.RequestIdFilter;
import io.factorialsystems.keel.app.tenantadmin.security.MfaPolicy;
import io.factorialsystems.keel.app.tenantadmin.security.MfaRequiredException;
import io.factorialsystems.keel.app.tenantadmin.stats.TenantStatsService;
import io.factorialsystems.keel.tenant.AuditEntry;
import io.factorialsystems.keel.tenant.AuditTrail;
import io.factorialsystems.keel.tenant.Tenant;
import io.factorialsystems.keel.tenant.TenantAdminService;
import io.factorialsystems.keel.tenant.command.CloseTenant;
import io.factorialsystems.keel.tenant.command.CreateTenant;
import io.factorialsystems.keel.tenant.command.ResumeTenant;
import io.factorialsystems.keel.tenant.command.SuspendTenant;
import io.factorialsystems.keel.tenant.exceptions.TenantNotFoundException;
import io.factorialsystems.keel.tenant.exceptions.TenantProvisioningException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Control-plane tenant API (§8). Reads require {@code support-readonly} + {@code
 * SCOPE_tenant:read}; state changes require the operator/super-admin role, the matching scope, and
 * an MFA'd token, carry an {@code Idempotency-Key}, and write an {@code audit_log} row (FR-1.2.6).
 * Errors are RFC 7807 problem+json (see {@link ApiExceptionHandler}).
 */
@RestController
@RequestMapping("/v1/tenants")
class TenantController {

  private static final Logger log = LoggerFactory.getLogger(TenantController.class);
  private static final int DEFAULT_LIMIT = 20;

  private final TenantAdminService service;
  private final AuditTrail audit;
  private final MfaPolicy mfa;
  private final TenantStatsService stats;

  TenantController(
      TenantAdminService service, AuditTrail audit, MfaPolicy mfa, TenantStatsService stats) {
    this.service = service;
    this.audit = audit;
    this.mfa = mfa;
    this.stats = stats;
  }

  @PostMapping
  @PreAuthorize(
      "hasRole('tenant-provisioning-operator') and hasAuthority('SCOPE_tenant:provision')")
  ResponseEntity<TenantResponse> create(
      @AuthenticationPrincipal Jwt jwt,
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @Valid @RequestBody CreateTenantRequest request,
      HttpServletRequest http) {

    requireMfa(jwt, null, "tenant.create", http);

    UUID id;
    try {
      id = service.create(new CreateTenant(idempotencyKey, request.name()));
    } catch (TenantProvisioningException e) {
      writeAudit(jwt, e.tenantId(), "tenant.create", "FAILED", http, errorDetail(e));
      throw e;
    }
    Tenant tenant = service.find(id).orElseThrow(() -> new TenantNotFoundException(id));
    writeAudit(jwt, id, "tenant.create", "SUCCESS", http, null);

    return ResponseEntity.created(URI.create("/v1/tenants/" + id))
        .body(TenantResponse.from(tenant));
  }

  @GetMapping("/{id}")
  @PreAuthorize("hasRole('support-readonly') and hasAuthority('SCOPE_tenant:read')")
  TenantDetailResponse get(@PathVariable UUID id) {
    return service
        .findDetail(id)
        .map(TenantDetailResponse::from)
        .orElseThrow(() -> new TenantNotFoundException(id));
  }

  /** Vital stats: open ledger accounts (event-sourced projection) and Keycloak realm users. */
  @GetMapping("/{id}/stats")
  @PreAuthorize("hasRole('support-readonly') and hasAuthority('SCOPE_tenant:read')")
  TenantStatsResponse stats(@PathVariable UUID id) {
    // 404 if the tenant does not exist, so the caller distinguishes "no tenant" from "zero stats".
    service.find(id).orElseThrow(() -> new TenantNotFoundException(id));
    return TenantStatsResponse.from(stats.forTenant(id));
  }

  @GetMapping
  @PreAuthorize("hasRole('support-readonly') and hasAuthority('SCOPE_tenant:read')")
  PageResponse<TenantResponse> list(
      @RequestParam(required = false) UUID cursor,
      @RequestParam(defaultValue = "" + DEFAULT_LIMIT) int limit) {
    PageResponse<Tenant> page = service.list(cursor, limit);
    return new PageResponse<>(
        page.items().stream().map(TenantResponse::from).toList(),
        page.nextCursor(),
        page.hasMore());
  }

  @PostMapping("/{id}/suspend")
  @PreAuthorize("hasRole('tenant-provisioning-operator') and hasAuthority('SCOPE_tenant:suspend')")
  ResponseEntity<Void> suspend(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID id,
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @RequestBody(required = false) LifecycleRequest request,
      HttpServletRequest http) {
    requireMfa(jwt, id, "tenant.suspend", http);
    service.suspend(new SuspendTenant(idempotencyKey, id, reasonOf(request)));
    writeAudit(jwt, id, "tenant.suspend", "SUCCESS", http, null);
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/{id}/resume")
  @PreAuthorize("hasRole('tenant-provisioning-operator') and hasAuthority('SCOPE_tenant:suspend')")
  ResponseEntity<Void> resume(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID id,
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      HttpServletRequest http) {
    requireMfa(jwt, id, "tenant.resume", http);
    service.resume(new ResumeTenant(idempotencyKey, id));
    writeAudit(jwt, id, "tenant.resume", "SUCCESS", http, null);
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/{id}/close")
  @PreAuthorize("hasRole('platform-super-admin') and hasAuthority('SCOPE_tenant:suspend')")
  ResponseEntity<Void> close(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID id,
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @RequestBody(required = false) LifecycleRequest request,
      HttpServletRequest http) {
    requireMfa(jwt, id, "tenant.close", http);
    service.close(new CloseTenant(idempotencyKey, id, reasonOf(request)));
    writeAudit(jwt, id, "tenant.close", "SUCCESS", http, null);
    return ResponseEntity.noContent().build();
  }

  // --- helpers ---------------------------------------------------------------

  private void requireMfa(Jwt jwt, UUID tenantId, String action, HttpServletRequest http) {
    if (!mfa.satisfiedBy(jwt)) {
      writeAudit(jwt, tenantId, action, "DENIED_MFA", http, Map.of("reason", "mfa_required"));
      throw new MfaRequiredException();
    }
  }

  /**
   * Write the audit row. Best-effort: an audit failure is logged but never propagated, so a logging
   * glitch can never turn a completed operation into a 500 (the audit runs after the saga commits).
   */
  private void writeAudit(
      Jwt jwt,
      UUID tenantId,
      String action,
      String outcome,
      HttpServletRequest http,
      Map<String, Object> extra) {
    try {
      Map<String, Object> detail = new HashMap<>();
      if (extra != null) {
        detail.putAll(extra);
      }
      detail.put("request_id", MDC.get(RequestIdFilter.MDC_KEY));
      audit.record(
          new AuditEntry(jwt.getSubject(), tenantId, action, outcome, clientIp(http), detail));
    } catch (RuntimeException e) {
      log.error(
          "audit write failed for action {} (outcome {}): {}", action, outcome, e.getMessage());
    }
  }

  private static Map<String, Object> errorDetail(Throwable e) {
    Map<String, Object> detail = new HashMap<>();
    detail.put("error", String.valueOf(e.getMessage()));
    return detail;
  }

  private static String reasonOf(LifecycleRequest request) {
    return request == null ? null : request.reason();
  }

  private static String clientIp(HttpServletRequest http) {
    String forwarded = http.getHeader("X-Forwarded-For");
    if (forwarded != null && !forwarded.isBlank()) {
      return forwarded.split(",")[0].trim();
    }
    return http.getRemoteAddr();
  }
}
