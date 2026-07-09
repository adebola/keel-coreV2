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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * Tier-1 invariant properties (I-1, I-5 static half): pure validation math, no database. Journals
 * are generated balanced-by-construction; mutations must be rejected with the exact canonical code.
 */
class JournalValidatorPropertyTest {

  private static final List<Asset> ASSETS = List.of(Asset.NGN, Asset.E_NGN, Asset.C_NGN);

  @Provide
  Arbitrary<List<PostingLine>> balancedJournals() {
    Arbitrary<Asset> assets = Arbitraries.of(ASSETS);
    Arbitrary<List<Long>> amounts =
        Arbitraries.longs().between(0, 1_000_000_000_000L).list().ofMinSize(1).ofMaxSize(6);
    Arbitrary<List<Boolean>> sides = Arbitraries.of(true, false).list().ofMinSize(6).ofMaxSize(6);
    return net.jqwik.api.Combinators.combine(assets, amounts, sides)
        .as(JournalValidatorPropertyTest::balancedJournal);
  }

  /** Builds n random legs then closes the journal with one balancing leg. */
  private static List<PostingLine> balancedJournal(
      Asset asset, List<Long> amounts, List<Boolean> debitFlags) {
    List<PostingLine> legs = new ArrayList<>();
    BigInteger debits = BigInteger.ZERO;
    BigInteger credits = BigInteger.ZERO;
    for (int i = 0; i < amounts.size(); i++) {
      boolean debit = debitFlags.get(i % debitFlags.size());
      BigInteger amount = BigInteger.valueOf(amounts.get(i));
      legs.add(
          new PostingLine(
              UUID.randomUUID(),
              debit ? Direction.DEBIT : Direction.CREDIT,
              Money.ofMinor(amount, asset)));
      if (debit) debits = debits.add(amount);
      else credits = credits.add(amount);
    }
    int cmp = debits.compareTo(credits);
    BigInteger imbalance = debits.subtract(credits).abs();
    legs.add(
        new PostingLine(
            UUID.randomUUID(),
            cmp > 0 ? Direction.CREDIT : Direction.DEBIT,
            Money.ofMinor(imbalance, asset)));
    return legs;
  }

  @Property(tries = 2000)
  void balancedJournalsAreAccepted(@ForAll("balancedJournals") List<PostingLine> journal) {
    Asset asset = JournalValidator.validate(journal);
    assertThat(asset).isEqualTo(journal.get(0).amount().asset());
  }

  @Property(tries = 2000)
  void perturbingAnyLegUnbalancesTheJournal(
      @ForAll("balancedJournals") List<PostingLine> journal,
      @ForAll("legIndex") int index,
      @ForAll("delta") long delta) {
    List<PostingLine> mutated = new ArrayList<>(journal);
    PostingLine target = mutated.get(index % mutated.size());
    mutated.set(
        index % mutated.size(),
        new PostingLine(
            target.accountId(),
            target.direction(),
            Money.ofMinor(
                target.amount().minorUnits().add(BigInteger.valueOf(delta)),
                target.amount().asset())));
    assertThatThrownBy(() -> JournalValidator.validate(mutated))
        .isInstanceOf(LedgerException.class)
        .matches(t -> ((LedgerException) t).code() == LedgerErrorCode.JOURNAL_UNBALANCED);
  }

  @Provide
  Arbitrary<Integer> legIndex() {
    return Arbitraries.integers().between(0, 6);
  }

  @Provide
  Arbitrary<Long> delta() {
    return Arbitraries.longs().between(1, 1_000_000L);
  }

  @Property(tries = 1000)
  void mixingAssetsIsRejectedAsCrossAsset(@ForAll("balancedJournals") List<PostingLine> journal) {
    // Re-tag one leg with a different asset, same amount: numerically balanced, still rejected.
    Asset original = journal.get(0).amount().asset();
    Asset other = ASSETS.stream().filter(a -> !a.equals(original)).findFirst().orElseThrow();
    List<PostingLine> mutated = new ArrayList<>(journal);
    PostingLine target = mutated.get(0);
    mutated.set(
        0,
        new PostingLine(
            target.accountId(),
            target.direction(),
            Money.ofMinor(target.amount().minorUnits(), other)));
    assertThatThrownBy(() -> JournalValidator.validate(mutated))
        .isInstanceOf(LedgerException.class)
        .matches(t -> ((LedgerException) t).code() == LedgerErrorCode.CROSS_ASSET_JOURNAL);
  }

  @Property(tries = 1000)
  void anyNegativeLegIsRejected(
      @ForAll("balancedJournals") List<PostingLine> journal, @ForAll("delta") long magnitude) {
    List<PostingLine> mutated = new ArrayList<>(journal);
    PostingLine target = mutated.get(0);
    mutated.set(
        0,
        new PostingLine(
            target.accountId(),
            target.direction(),
            Money.ofMinor(BigInteger.valueOf(-magnitude), target.amount().asset())));
    assertThatThrownBy(() -> JournalValidator.validate(mutated))
        .isInstanceOf(LedgerException.class)
        .matches(t -> ((LedgerException) t).code() == LedgerErrorCode.NEGATIVE_AMOUNT);
  }
}
