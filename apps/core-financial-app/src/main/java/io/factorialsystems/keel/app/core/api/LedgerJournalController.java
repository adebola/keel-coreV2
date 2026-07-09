package io.factorialsystems.keel.app.core.api;

import io.factorialsystems.keel.app.core.api.LedgerDtos.JournalIdResponse;
import io.factorialsystems.keel.app.core.api.LedgerDtos.JournalResponse;
import io.factorialsystems.keel.app.core.api.LedgerDtos.PostJournalRequest;
import io.factorialsystems.keel.app.core.api.LedgerDtos.ReasonRequest;
import io.factorialsystems.keel.ledger.LedgerQueryService;
import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.ledger.command.ReverseJournal;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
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
import org.springframework.web.bind.annotation.RestController;

/**
 * Journal write + read surface (FR-2.11.2/3). Reversal requires the elevated {@code ledger:reverse}
 * scope and records the acting identity from the verified token (FR-2.7.4).
 */
@RestController
@RequestMapping("/v1/ledger/journals")
class LedgerJournalController {

  private final LedgerService ledger;
  private final LedgerQueryService queries;
  private final MoneyResolver money;

  LedgerJournalController(LedgerService ledger, LedgerQueryService queries, MoneyResolver money) {
    this.ledger = ledger;
    this.queries = queries;
    this.money = money;
  }

  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_ledger:post')")
  ResponseEntity<JournalIdResponse> post(
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @Valid @RequestBody PostJournalRequest request) {
    List<PostingLine> legs =
        request.postings().stream()
            .map(
                leg ->
                    new PostingLine(
                        leg.accountId(),
                        leg.direction(),
                        money.resolve(leg.amountMinor(), leg.assetCode())))
            .toList();
    UUID journalId =
        ledger.post(
            new PostJournal(idempotencyKey, request.description(), request.correlationId(), legs));
    return ResponseEntity.created(URI.create("/v1/ledger/journals/" + journalId))
        .body(new JournalIdResponse(journalId));
  }

  @PostMapping("/{journalId}/reverse")
  @PreAuthorize("hasAuthority('SCOPE_ledger:reverse')")
  ResponseEntity<JournalIdResponse> reverse(
      @AuthenticationPrincipal Jwt jwt,
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @PathVariable UUID journalId,
      @RequestBody(required = false) ReasonRequest request) {
    UUID reversalId =
        ledger.reverse(
            new ReverseJournal(
                idempotencyKey,
                journalId,
                request == null ? null : request.reason(),
                jwt.getSubject()));
    return ResponseEntity.created(URI.create("/v1/ledger/journals/" + reversalId))
        .body(new JournalIdResponse(reversalId));
  }

  @GetMapping("/{journalId}")
  @PreAuthorize("hasAuthority('SCOPE_ledger:read')")
  ResponseEntity<JournalResponse> find(@PathVariable UUID journalId) {
    return queries
        .journal(journalId)
        .map(view -> ResponseEntity.ok(JournalResponse.from(view)))
        .orElseGet(() -> ResponseEntity.notFound().build());
  }
}
