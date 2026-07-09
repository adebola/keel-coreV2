package io.factorialsystems.keel.app.core.api;

import io.factorialsystems.keel.ledger.BalanceView;
import io.factorialsystems.keel.ledger.JournalView;
import io.factorialsystems.keel.ledger.LedgerAccount;
import io.factorialsystems.keel.ledger.PostingView;
import io.factorialsystems.keel.ledger.StatementLine;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.math.BigInteger;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Wire shapes for /v1/ledger. Amounts travel as integer minor units + asset code - the Money value
 * type never crosses the API boundary.
 */
final class LedgerDtos {

  private LedgerDtos() {}

  // --- requests ---

  record OpenAccountRequest(
      @NotBlank String displayNumber,
      @NotBlank String classification,
      @NotBlank String assetCode,
      @NotNull io.factorialsystems.keel.ledger.Direction normalSide,
      BigInteger overdraftFloorMinor) {}

  record ReasonRequest(String reason) {}

  record PostingLineRequest(
      @NotNull UUID accountId,
      @NotNull io.factorialsystems.keel.ledger.Direction direction,
      @NotNull BigInteger amountMinor,
      @NotBlank String assetCode) {}

  record PostJournalRequest(
      String description, UUID correlationId, @NotEmpty @Valid List<PostingLineRequest> postings) {}

  record PlaceHoldRequest(
      @NotNull UUID accountId,
      @NotNull BigInteger amountMinor,
      @NotBlank String assetCode,
      String reason,
      UUID correlationId) {}

  record CaptureHoldRequest(@NotNull UUID counterpartyAccountId, String description) {}

  // --- responses ---

  record AccountResponse(
      UUID accountId,
      String displayNumber,
      String classification,
      String assetCode,
      String normalSide,
      String state,
      BigInteger overdraftFloorMinor,
      Instant createdAt) {
    static AccountResponse from(LedgerAccount a) {
      return new AccountResponse(
          a.accountId(),
          a.displayNumber(),
          a.classification(),
          a.asset().code(),
          a.normalSide().name(),
          a.state().name(),
          a.overdraftFloor().minorUnits(),
          a.createdAt());
    }
  }

  record BalanceResponse(
      UUID accountId,
      String assetCode,
      BigInteger postedMinor,
      BigInteger heldMinor,
      BigInteger availableMinor,
      Long version,
      Instant asOf) {
    static BalanceResponse from(BalanceView view) {
      return new BalanceResponse(
          view.accountId(),
          view.posted().asset().code(),
          view.posted().minorUnits(),
          view.held().minorUnits(),
          view.available().minorUnits(),
          view.version(),
          null);
    }
  }

  record StatementLineResponse(
      long sequence,
      UUID journalId,
      Instant postedAt,
      String direction,
      BigInteger amountMinor,
      String assetCode,
      BigInteger balanceAfterMinor,
      String description) {
    static StatementLineResponse from(StatementLine line) {
      return new StatementLineResponse(
          line.sequence(),
          line.journalId(),
          line.postedAt(),
          line.direction().name(),
          line.amount().minorUnits(),
          line.amount().asset().code(),
          line.balanceAfter().minorUnits(),
          line.description());
    }
  }

  record PostingResponse(
      UUID accountId,
      String direction,
      BigInteger amountMinor,
      String assetCode,
      BigInteger balanceAfterMinor,
      long sequence) {
    static PostingResponse from(PostingView view) {
      return new PostingResponse(
          view.accountId(),
          view.direction().name(),
          view.amount().minorUnits(),
          view.amount().asset().code(),
          view.balanceAfter().minorUnits(),
          view.sequence());
    }
  }

  record JournalResponse(
      UUID journalId,
      UUID correlationId,
      UUID reverses,
      UUID reversedBy,
      String description,
      Instant postedAt,
      List<PostingResponse> postings) {
    static JournalResponse from(JournalView view) {
      return new JournalResponse(
          view.journalId(),
          view.correlationId(),
          view.reverses(),
          view.reversedBy(),
          view.description(),
          view.postedAt(),
          view.postings().stream().map(PostingResponse::from).toList());
    }
  }

  record JournalIdResponse(UUID journalId) {}

  record HoldIdResponse(UUID holdId) {}
}
