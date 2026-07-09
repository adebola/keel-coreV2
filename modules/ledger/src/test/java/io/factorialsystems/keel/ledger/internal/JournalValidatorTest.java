package io.factorialsystems.keel.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.LedgerErrorCode;
import io.factorialsystems.keel.ledger.LedgerException;
import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.Money;
import java.math.BigInteger;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JournalValidatorTest {

  private static PostingLine leg(Direction direction, long minor, Asset asset) {
    return new PostingLine(UUID.randomUUID(), direction, Money.ofMinor(minor, asset));
  }

  private static LedgerErrorCode codeOf(Throwable t) {
    return ((LedgerException) t).code();
  }

  @Test
  void acceptsABalancedTwoLegJournalAndReturnsItsAsset() {
    Asset asset =
        JournalValidator.validate(
            List.of(leg(Direction.DEBIT, 100, Asset.NGN), leg(Direction.CREDIT, 100, Asset.NGN)));
    assertThat(asset).isEqualTo(Asset.NGN);
  }

  @Test
  void acceptsABalancedMultiLegJournal() {
    JournalValidator.validate(
        List.of(
            leg(Direction.DEBIT, 100, Asset.NGN),
            leg(Direction.CREDIT, 60, Asset.NGN),
            leg(Direction.CREDIT, 40, Asset.NGN)));
  }

  @Test
  void rejectsAnUnbalancedJournal() {
    assertThatThrownBy(
            () ->
                JournalValidator.validate(
                    List.of(
                        leg(Direction.DEBIT, 100, Asset.NGN),
                        leg(Direction.CREDIT, 99, Asset.NGN))))
        .isInstanceOf(LedgerException.class)
        .matches(t -> codeOf(t) == LedgerErrorCode.JOURNAL_UNBALANCED);
  }

  @Test
  void rejectsFewerThanTwoLegs() {
    assertThatThrownBy(() -> JournalValidator.validate(List.of()))
        .matches(t -> codeOf(t) == LedgerErrorCode.JOURNAL_UNBALANCED);
    assertThatThrownBy(() -> JournalValidator.validate(List.of(leg(Direction.DEBIT, 0, Asset.NGN))))
        .matches(t -> codeOf(t) == LedgerErrorCode.JOURNAL_UNBALANCED);
  }

  @Test
  void rejectsACrossAssetJournalEvenIfNumericallyBalanced() {
    assertThatThrownBy(
            () ->
                JournalValidator.validate(
                    List.of(
                        leg(Direction.DEBIT, 100, Asset.NGN),
                        leg(Direction.CREDIT, 100, Asset.C_NGN))))
        .matches(t -> codeOf(t) == LedgerErrorCode.CROSS_ASSET_JOURNAL);
  }

  @Test
  void rejectsANegativeAmount() {
    assertThatThrownBy(
            () ->
                JournalValidator.validate(
                    List.of(
                        leg(Direction.DEBIT, -100, Asset.NGN),
                        leg(Direction.CREDIT, -100, Asset.NGN))))
        .matches(t -> codeOf(t) == LedgerErrorCode.NEGATIVE_AMOUNT);
  }

  @Test
  void rejectsAMissingDirection() {
    assertThatThrownBy(
            () ->
                JournalValidator.validate(
                    List.of(
                        new PostingLine(UUID.randomUUID(), null, Money.ofMinor(100, Asset.NGN)),
                        leg(Direction.CREDIT, 100, Asset.NGN))))
        .matches(t -> codeOf(t) == LedgerErrorCode.INVALID_POSTING_DIRECTION);
  }

  @Test
  void signedDeltaFollowsTheNormalSideTruthTable() {
    BigInteger amount = BigInteger.valueOf(100);
    // FR-2.2.4: increase when direction matches the normal side, decrease otherwise.
    assertThat(JournalValidator.signedDelta(Direction.DEBIT, Direction.DEBIT, amount))
        .isEqualTo(amount);
    assertThat(JournalValidator.signedDelta(Direction.CREDIT, Direction.CREDIT, amount))
        .isEqualTo(amount);
    assertThat(JournalValidator.signedDelta(Direction.DEBIT, Direction.CREDIT, amount))
        .isEqualTo(amount.negate());
    assertThat(JournalValidator.signedDelta(Direction.CREDIT, Direction.DEBIT, amount))
        .isEqualTo(amount.negate());
  }
}
