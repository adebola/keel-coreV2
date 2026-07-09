package io.factorialsystems.keel.app.core.api;

import io.factorialsystems.keel.app.core.api.LedgerDtos.CaptureHoldRequest;
import io.factorialsystems.keel.app.core.api.LedgerDtos.HoldIdResponse;
import io.factorialsystems.keel.app.core.api.LedgerDtos.JournalIdResponse;
import io.factorialsystems.keel.app.core.api.LedgerDtos.PlaceHoldRequest;
import io.factorialsystems.keel.app.core.api.LedgerDtos.ReasonRequest;
import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.ledger.command.CaptureHold;
import io.factorialsystems.keel.ledger.command.PlaceHold;
import io.factorialsystems.keel.ledger.command.ReleaseHold;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Hold lifecycle: place / release / capture (FR-2.6). */
@RestController
@RequestMapping("/v1/ledger/holds")
class LedgerHoldController {

  private final LedgerService ledger;
  private final MoneyResolver money;

  LedgerHoldController(LedgerService ledger, MoneyResolver money) {
    this.ledger = ledger;
    this.money = money;
  }

  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_ledger:post')")
  ResponseEntity<HoldIdResponse> place(
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @Valid @RequestBody PlaceHoldRequest request) {
    UUID holdId =
        ledger.placeHold(
            new PlaceHold(
                idempotencyKey,
                request.accountId(),
                money.resolve(request.amountMinor(), request.assetCode()),
                request.reason(),
                request.correlationId()));
    return ResponseEntity.created(URI.create("/v1/ledger/holds/" + holdId))
        .body(new HoldIdResponse(holdId));
  }

  @PostMapping("/{holdId}/release")
  @PreAuthorize("hasAuthority('SCOPE_ledger:post')")
  ResponseEntity<Void> release(
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @PathVariable UUID holdId,
      @RequestBody(required = false) ReasonRequest request) {
    ledger.releaseHold(
        new ReleaseHold(idempotencyKey, holdId, request == null ? null : request.reason()));
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/{holdId}/capture")
  @PreAuthorize("hasAuthority('SCOPE_ledger:post')")
  ResponseEntity<JournalIdResponse> capture(
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @PathVariable UUID holdId,
      @Valid @RequestBody CaptureHoldRequest request) {
    UUID journalId =
        ledger.captureHold(
            new CaptureHold(
                idempotencyKey, holdId, request.counterpartyAccountId(), request.description()));
    return ResponseEntity.created(URI.create("/v1/ledger/journals/" + journalId))
        .body(new JournalIdResponse(journalId));
  }
}
