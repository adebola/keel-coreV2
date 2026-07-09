package io.factorialsystems.keel.app.core.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.factorialsystems.keel.app.core.AbstractLedgerIT;
import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.LedgerAccountService;
import io.factorialsystems.keel.ledger.LedgerErrorCode;
import io.factorialsystems.keel.ledger.LedgerException;
import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.ledger.command.CaptureHold;
import io.factorialsystems.keel.ledger.command.OpenAccount;
import io.factorialsystems.keel.ledger.command.PlaceHold;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.ledger.command.ReleaseHold;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.Money;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LedgerHoldIT extends AbstractLedgerIT {

  @Autowired LedgerService ledger;
  @Autowired LedgerAccountService accounts;
  @Autowired JdbcTemplate jdbc;

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private static LedgerErrorCode codeOf(Throwable t) {
    return ((LedgerException) t).code();
  }

  private UUID open(Direction side) {
    return accounts.open(
        new OpenAccount(key(), "DN-" + UUID.randomUUID(), "test", "NGN", side, null));
  }

  /** Funded CREDIT-normal deposit account plus its DEBIT-normal cash counterparty. */
  private UUID[] funded(long minor) {
    UUID cash = open(Direction.DEBIT);
    UUID deposit = open(Direction.CREDIT);
    ledger.post(
        new PostJournal(
            key(),
            "fund",
            null,
            List.of(
                new PostingLine(cash, Direction.DEBIT, Money.ofMinor(minor, Asset.NGN)),
                new PostingLine(deposit, Direction.CREDIT, Money.ofMinor(minor, Asset.NGN)))));
    return new UUID[] {cash, deposit};
  }

  private BigInteger balanceCol(UUID accountId, String col) {
    return jdbc.queryForObject(
            "SELECT " + col + " FROM ledger_balance WHERE account_id = ?",
            BigDecimal.class,
            accountId)
        .toBigInteger();
  }

  @Test
  void placeReducesAvailabilityWithoutTouchingPostedBalance() {
    UUID[] pair = funded(10_000);
    UUID holdId =
        ledger.placeHold(
            new PlaceHold(key(), pair[1], Money.ofMinor(4_000, Asset.NGN), "card-auth", null));
    assertThat(balanceCol(pair[1], "posted_minor")).isEqualTo(BigInteger.valueOf(10_000));
    assertThat(balanceCol(pair[1], "hold_minor")).isEqualTo(BigInteger.valueOf(4_000));
    assertThat(
            jdbc.queryForObject(
                "SELECT state FROM ledger_hold WHERE hold_id = ?", String.class, holdId))
        .isEqualTo("PLACED");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM ledger_event WHERE type = 'ledger.hold.placed'",
                Integer.class))
        .isGreaterThanOrEqualTo(1);

    // The held amount is unavailable: a debit that fits posted but not available is rejected.
    assertThatThrownBy(
            () ->
                ledger.post(
                    new PostJournal(
                        key(),
                        "spend",
                        null,
                        List.of(
                            new PostingLine(
                                pair[1], Direction.DEBIT, Money.ofMinor(7_000, Asset.NGN)),
                            new PostingLine(
                                pair[0], Direction.CREDIT, Money.ofMinor(7_000, Asset.NGN))))))
        .matches(t -> codeOf(t) == LedgerErrorCode.INSUFFICIENT_AVAILABLE_BALANCE);
  }

  @Test
  void placeBeyondAvailabilityIsRejected() {
    UUID[] pair = funded(1_000);
    assertThatThrownBy(
            () ->
                ledger.placeHold(
                    new PlaceHold(key(), pair[1], Money.ofMinor(1_500, Asset.NGN), "x", null)))
        .matches(t -> codeOf(t) == LedgerErrorCode.INSUFFICIENT_AVAILABLE_BALANCE);
    assertThatThrownBy(
            () ->
                ledger.placeHold(
                    new PlaceHold(key(), pair[1], Money.ofMinor(0, Asset.NGN), "x", null)))
        .matches(t -> codeOf(t) == LedgerErrorCode.NEGATIVE_AMOUNT);
    assertThatThrownBy(
            () ->
                ledger.placeHold(
                    new PlaceHold(
                        key(), pair[1], Money.ofMinor(100, Asset.C_NGN), "wrong-asset", null)))
        .matches(t -> codeOf(t) == LedgerErrorCode.MISMATCHED_ASSET);
    assertThatThrownBy(
            () ->
                ledger.placeHold(
                    new PlaceHold(
                        key(), UUID.randomUUID(), Money.ofMinor(100, Asset.NGN), "ghost", null)))
        .matches(t -> codeOf(t) == LedgerErrorCode.ACCOUNT_NOT_OPEN);
  }

  @Test
  void releaseRestoresAvailabilityExactlyOnce() {
    UUID[] pair = funded(5_000);
    UUID holdId =
        ledger.placeHold(new PlaceHold(key(), pair[1], Money.ofMinor(2_000, Asset.NGN), "x", null));
    ledger.releaseHold(new ReleaseHold(key(), holdId, "expired"));
    assertThat(balanceCol(pair[1], "hold_minor")).isEqualTo(BigInteger.ZERO);

    // Double release (new key) names the conflict; replay (same command) is a no-op.
    assertThatThrownBy(() -> ledger.releaseHold(new ReleaseHold(key(), holdId, "again")))
        .matches(t -> codeOf(t) == LedgerErrorCode.HOLD_ALREADY_RELEASED);
    assertThatThrownBy(() -> ledger.releaseHold(new ReleaseHold(key(), UUID.randomUUID(), "ghost")))
        .matches(t -> codeOf(t) == LedgerErrorCode.HOLD_NOT_FOUND);
  }

  @Test
  void releaseReplayIsIdempotent() {
    UUID[] pair = funded(5_000);
    UUID holdId =
        ledger.placeHold(new PlaceHold(key(), pair[1], Money.ofMinor(2_000, Asset.NGN), "x", null));
    ReleaseHold release = new ReleaseHold(key(), holdId, "expired");
    ledger.releaseHold(release);
    ledger.releaseHold(release); // replay: no error, hold_minor stays 0
    assertThat(balanceCol(pair[1], "hold_minor")).isEqualTo(BigInteger.ZERO);
  }

  @Test
  void captureTurnsTheHoldIntoAPostedJournalAtomically() {
    UUID[] pair = funded(10_000);
    UUID fees = open(Direction.CREDIT);
    UUID holdId =
        ledger.placeHold(
            new PlaceHold(key(), pair[1], Money.ofMinor(3_000, Asset.NGN), "card-auth", null));

    UUID journalId = ledger.captureHold(new CaptureHold(key(), holdId, fees, "settlement"));

    // Hold cleared, posted moved, all in one transaction (FR-2.6.3).
    assertThat(balanceCol(pair[1], "hold_minor")).isEqualTo(BigInteger.ZERO);
    assertThat(balanceCol(pair[1], "posted_minor")).isEqualTo(BigInteger.valueOf(7_000));
    assertThat(balanceCol(fees, "posted_minor")).isEqualTo(BigInteger.valueOf(3_000));
    assertThat(
            jdbc.queryForObject(
                "SELECT state FROM ledger_hold WHERE hold_id = ?", String.class, holdId))
        .isEqualTo("CAPTURED");
    assertThat(
            jdbc.queryForObject(
                "SELECT capture_journal_id FROM ledger_hold WHERE hold_id = ?", UUID.class, holdId))
        .isEqualTo(journalId);

    // hold.captured is caused by the capture journal's posted event, same correlation.
    List<UUID> causation =
        jdbc.queryForList(
            "SELECT causation_id FROM ledger_event WHERE type = 'ledger.hold.captured'",
            UUID.class);
    assertThat(causation).isNotEmpty();
    assertThat(causation.get(causation.size() - 1)).isNotNull();

    // Terminal states are named.
    assertThatThrownBy(() -> ledger.captureHold(new CaptureHold(key(), holdId, fees, "again")))
        .matches(t -> codeOf(t) == LedgerErrorCode.HOLD_ALREADY_CAPTURED);
    assertThatThrownBy(() -> ledger.releaseHold(new ReleaseHold(key(), holdId, "late")))
        .matches(t -> codeOf(t) == LedgerErrorCode.HOLD_ALREADY_CAPTURED);
  }

  @Test
  void captureOfAReleasedHoldIsRejected() {
    UUID[] pair = funded(5_000);
    UUID fees = open(Direction.CREDIT);
    UUID holdId =
        ledger.placeHold(new PlaceHold(key(), pair[1], Money.ofMinor(1_000, Asset.NGN), "x", null));
    ledger.releaseHold(new ReleaseHold(key(), holdId, "expired"));
    assertThatThrownBy(() -> ledger.captureHold(new CaptureHold(key(), holdId, fees, "late")))
        .matches(t -> codeOf(t) == LedgerErrorCode.HOLD_ALREADY_RELEASED);
    assertThatThrownBy(
            () -> ledger.captureHold(new CaptureHold(key(), UUID.randomUUID(), fees, "ghost")))
        .matches(t -> codeOf(t) == LedgerErrorCode.HOLD_NOT_FOUND);
  }

  @Test
  void captureReplayReturnsTheSameJournal() {
    UUID[] pair = funded(5_000);
    UUID fees = open(Direction.CREDIT);
    UUID holdId =
        ledger.placeHold(new PlaceHold(key(), pair[1], Money.ofMinor(1_000, Asset.NGN), "x", null));
    CaptureHold capture = new CaptureHold(key(), holdId, fees, "settle");
    UUID first = ledger.captureHold(capture);
    UUID replay = ledger.captureHold(capture);
    assertThat(replay).isEqualTo(first);
    assertThat(balanceCol(fees, "posted_minor")).isEqualTo(BigInteger.valueOf(1_000));
  }
}
