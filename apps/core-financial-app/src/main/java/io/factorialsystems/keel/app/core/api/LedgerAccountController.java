package io.factorialsystems.keel.app.core.api;

import io.factorialsystems.keel.api.PageResponse;
import io.factorialsystems.keel.app.core.api.LedgerDtos.AccountResponse;
import io.factorialsystems.keel.app.core.api.LedgerDtos.BalanceResponse;
import io.factorialsystems.keel.app.core.api.LedgerDtos.OpenAccountRequest;
import io.factorialsystems.keel.app.core.api.LedgerDtos.ReasonRequest;
import io.factorialsystems.keel.app.core.api.LedgerDtos.StatementLineResponse;
import io.factorialsystems.keel.ledger.LedgerAccountService;
import io.factorialsystems.keel.ledger.LedgerQueryService;
import io.factorialsystems.keel.ledger.StatementLine;
import io.factorialsystems.keel.ledger.command.CloseAccount;
import io.factorialsystems.keel.ledger.command.FreezeAccount;
import io.factorialsystems.keel.ledger.command.OpenAccount;
import io.factorialsystems.keel.ledger.command.UnfreezeAccount;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ledger account lifecycle + read surface (FR-2.11). Writes carry an Idempotency-Key; scopes are
 * the authorisation contract (realm-per-tenant roles are tenant-defined).
 */
@RestController
@RequestMapping("/v1/ledger/accounts")
class LedgerAccountController {

  private final LedgerAccountService accounts;
  private final LedgerQueryService queries;

  LedgerAccountController(LedgerAccountService accounts, LedgerQueryService queries) {
    this.accounts = accounts;
    this.queries = queries;
  }

  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_ledger:write')")
  ResponseEntity<AccountResponse> open(
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @Valid @RequestBody OpenAccountRequest request) {
    UUID accountId =
        accounts.open(
            new OpenAccount(
                idempotencyKey,
                request.displayNumber(),
                request.classification(),
                request.assetCode(),
                request.normalSide(),
                request.overdraftFloorMinor()));
    AccountResponse body = AccountResponse.from(accounts.find(accountId).orElseThrow());
    return ResponseEntity.created(URI.create("/v1/ledger/accounts/" + accountId)).body(body);
  }

  @PostMapping("/{accountId}/freeze")
  @PreAuthorize("hasAuthority('SCOPE_ledger:write')")
  ResponseEntity<Void> freeze(
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @PathVariable UUID accountId,
      @RequestBody(required = false) ReasonRequest request) {
    accounts.freeze(new FreezeAccount(idempotencyKey, accountId, reasonOf(request)));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/{accountId}/unfreeze")
  @PreAuthorize("hasAuthority('SCOPE_ledger:write')")
  ResponseEntity<Void> unfreeze(
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @PathVariable UUID accountId,
      @RequestBody(required = false) ReasonRequest request) {
    accounts.unfreeze(new UnfreezeAccount(idempotencyKey, accountId, reasonOf(request)));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/{accountId}/close")
  @PreAuthorize("hasAuthority('SCOPE_ledger:admin')")
  ResponseEntity<Void> close(
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @PathVariable UUID accountId,
      @RequestBody(required = false) ReasonRequest request) {
    accounts.close(new CloseAccount(idempotencyKey, accountId, reasonOf(request)));
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/{accountId}")
  @PreAuthorize("hasAuthority('SCOPE_ledger:read')")
  ResponseEntity<AccountResponse> find(@PathVariable UUID accountId) {
    return accounts
        .find(accountId)
        .map(a -> ResponseEntity.ok(AccountResponse.from(a)))
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  @GetMapping("/{accountId}/balance")
  @PreAuthorize("hasAuthority('SCOPE_ledger:read')")
  ResponseEntity<BalanceResponse> balance(
      @PathVariable UUID accountId, @RequestParam(required = false) Instant asOf) {
    if (accounts.find(accountId).isEmpty()) {
      return ResponseEntity.notFound().build();
    }
    if (asOf != null) {
      var money = queries.balanceAsOf(accountId, asOf);
      return ResponseEntity.ok(
          new BalanceResponse(
              accountId, money.asset().code(), money.minorUnits(), null, null, null, asOf));
    }
    return ResponseEntity.ok(BalanceResponse.from(queries.balance(accountId)));
  }

  @GetMapping("/{accountId}/statement")
  @PreAuthorize("hasAuthority('SCOPE_ledger:read')")
  ResponseEntity<PageResponse<StatementLineResponse>> statement(
      @PathVariable UUID accountId,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "50") int limit) {
    if (accounts.find(accountId).isEmpty()) {
      return ResponseEntity.notFound().build();
    }
    PageResponse<StatementLine> page = queries.statement(accountId, cursor, limit);
    return ResponseEntity.ok(
        new PageResponse<>(
            page.items().stream().map(StatementLineResponse::from).toList(),
            page.nextCursor(),
            page.hasMore()));
  }

  private static String reasonOf(ReasonRequest request) {
    return request == null ? null : request.reason();
  }
}
