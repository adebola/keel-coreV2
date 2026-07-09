package io.factorialsystems.keel.app.core.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.factorialsystems.keel.app.core.AbstractLedgerIT;
import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.LedgerAccountService;
import io.factorialsystems.keel.ledger.LedgerException;
import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.ledger.command.CaptureHold;
import io.factorialsystems.keel.ledger.command.FreezeAccount;
import io.factorialsystems.keel.ledger.command.OpenAccount;
import io.factorialsystems.keel.ledger.command.PlaceHold;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.ledger.command.ReleaseHold;
import io.factorialsystems.keel.ledger.command.ReverseJournal;
import io.factorialsystems.keel.ledger.command.UnfreezeAccount;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.Money;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Tier-2 of the invariant suite (CLAUDE.md §6, ledger-build.md §D): random command sequences run
 * against the REAL service and mirrored into a trivially-simple in-memory model; the two must
 * agree, and invariants I-1..I-7 must hold in the database afterwards.
 *
 * <p>Model-based randomized testing rather than jqwik here: jqwik's engine does not participate in
 * Spring's TestContext lifecycle, so property annotations cannot inject the booted app. The
 * generator seed is logged - re-run any failure by pinning {@code -Dkeel.invariant.seed=...}.
 * (Tier-1, in modules/ledger, is real jqwik with shrinking over the pure validation core.)
 */
class LedgerInvariantPropertyIT extends AbstractLedgerIT {

  private static final Logger log = LoggerFactory.getLogger(LedgerInvariantPropertyIT.class);
  private static final int SEQUENCES = 20;
  private static final int COMMANDS_PER_SEQUENCE = 30;

  @Autowired LedgerService ledger;
  @Autowired LedgerAccountService accounts;
  @Autowired JdbcTemplate jdbc;

  // --- the in-memory model: deliberately naive, no shared code with the implementation ---

  static final class ModelAccount {
    final Direction normalSide;
    final BigInteger floor;
    BigInteger posted = BigInteger.ZERO;
    BigInteger held = BigInteger.ZERO;
    boolean frozen = false;

    ModelAccount(Direction normalSide, BigInteger floor) {
      this.normalSide = normalSide;
      this.floor = floor;
    }

    BigInteger available() {
      return posted.subtract(held).add(floor);
    }
  }

  record ModelJournal(List<PostingLine> legs) {}

  static final class Model {
    final Map<UUID, ModelAccount> accounts = new HashMap<>();
    final Map<UUID, ModelJournal> journals = new HashMap<>();
    final Set<UUID> reversed = new HashSet<>();
    final Map<UUID, BigInteger> liveHolds = new HashMap<>(); // holdId -> amount
    final Map<UUID, UUID> holdAccount = new HashMap<>();

    /** Applies a journal's legs; returns false (and leaves state untouched) if any rule breaks. */
    boolean tryApply(List<PostingLine> legs, boolean forcePost) {
      Map<UUID, BigInteger> next = new HashMap<>();
      for (PostingLine leg : legs) {
        ModelAccount account = accounts.get(leg.accountId());
        if (account == null || (!forcePost && account.frozen)) return false;
        BigInteger delta =
            leg.direction() == account.normalSide
                ? leg.amount().minorUnits()
                : leg.amount().minorUnits().negate();
        next.merge(leg.accountId(), delta, BigInteger::add);
      }
      if (!forcePost) {
        for (Map.Entry<UUID, BigInteger> e : next.entrySet()) {
          if (e.getValue().signum() >= 0) continue;
          ModelAccount account = accounts.get(e.getKey());
          if (account.available().add(e.getValue()).signum() < 0) return false;
        }
      }
      next.forEach((id, delta) -> accounts.get(id).posted = accounts.get(id).posted.add(delta));
      return true;
    }
  }

  @Test
  void randomCommandSequencesPreserveEveryInvariant() {
    long seed =
        Long.getLong("keel.invariant.seed", new SplittableRandom().nextLong(Long.MAX_VALUE));
    log.info("ledger invariant suite seed = {} (pin with -Dkeel.invariant.seed)", seed);
    SplittableRandom random = new SplittableRandom(seed);

    for (int s = 0; s < SEQUENCES; s++) {
      runSequence(random, s);
    }
  }

  private void runSequence(SplittableRandom random, int sequenceIndex) {
    Model model = new Model();
    List<UUID> ids = new ArrayList<>();

    // 3-6 accounts, mixed normal sides, some with an overdraft floor.
    int accountCount = 3 + random.nextInt(4);
    for (int i = 0; i < accountCount; i++) {
      Direction side = random.nextBoolean() ? Direction.DEBIT : Direction.CREDIT;
      BigInteger floor =
          random.nextInt(4) == 0 ? BigInteger.valueOf(random.nextInt(5_000)) : BigInteger.ZERO;
      UUID id =
          accounts.open(
              new OpenAccount(key(), "DN-" + UUID.randomUUID(), "prop", "NGN", side, floor));
      ids.add(id);
      model.accounts.put(id, new ModelAccount(side, floor));
    }

    for (int c = 0; c < COMMANDS_PER_SEQUENCE; c++) {
      int action = random.nextInt(10);
      switch (action) {
        case 0, 1, 2, 3, 4 -> postRandomJournal(random, model, ids);
        case 5 -> placeRandomHold(random, model, ids);
        case 6 -> releaseRandomHold(random, model);
        case 7 -> captureRandomHold(random, model, ids);
        case 8 -> reverseRandomJournal(random, model);
        case 9 -> toggleFreeze(random, model, ids);
        default -> throw new IllegalStateException();
      }
    }

    assertInvariants(model, ids, sequenceIndex);
  }

  private void postRandomJournal(SplittableRandom random, Model model, List<UUID> ids) {
    UUID a = ids.get(random.nextInt(ids.size()));
    UUID b = ids.get(random.nextInt(ids.size()));
    if (a.equals(b)) return;
    Money amount = Money.ofMinor(random.nextInt(10_000), Asset.NGN);
    List<PostingLine> legs =
        List.of(
            new PostingLine(a, Direction.DEBIT, amount),
            new PostingLine(b, Direction.CREDIT, amount));
    UUID journalId = null;
    try {
      journalId = ledger.post(new PostJournal(key(), "prop", null, legs));
    } catch (LedgerException e) {
      // The naive model must agree this journal is inadmissible.
      assertThat(model.tryApply(legs, false))
          .as("service rejected (%s) but model would accept", e.code().wire())
          .isFalse();
      return;
    }
    assertThat(model.tryApply(legs, false)).as("service accepted but model would reject").isTrue();
    model.journals.put(journalId, new ModelJournal(legs));
  }

  private void placeRandomHold(SplittableRandom random, Model model, List<UUID> ids) {
    UUID account = ids.get(random.nextInt(ids.size()));
    BigInteger amount = BigInteger.valueOf(1 + random.nextInt(5_000));
    ModelAccount m = model.accounts.get(account);
    boolean modelAccepts =
        !m.frozen && m.available().subtract(amount).signum() >= 0 && amount.signum() > 0;
    try {
      UUID holdId =
          ledger.placeHold(
              new PlaceHold(key(), account, Money.ofMinor(amount, Asset.NGN), "prop", null));
      assertThat(modelAccepts).as("service placed hold the model rejects").isTrue();
      m.held = m.held.add(amount);
      model.liveHolds.put(holdId, amount);
      model.holdAccount.put(holdId, account);
    } catch (LedgerException e) {
      assertThat(modelAccepts)
          .as("service rejected hold (%s) the model accepts", e.code().wire())
          .isFalse();
    }
  }

  private void releaseRandomHold(SplittableRandom random, Model model) {
    if (model.liveHolds.isEmpty()) return;
    UUID holdId = pick(random, model.liveHolds.keySet());
    ledger.releaseHold(new ReleaseHold(key(), holdId, "prop"));
    BigInteger amount = model.liveHolds.remove(holdId);
    UUID account = model.holdAccount.remove(holdId);
    model.accounts.get(account).held = model.accounts.get(account).held.subtract(amount);
  }

  private void captureRandomHold(SplittableRandom random, Model model, List<UUID> ids) {
    if (model.liveHolds.isEmpty()) return;
    UUID holdId = pick(random, model.liveHolds.keySet());
    UUID heldAccount = model.holdAccount.get(holdId);
    UUID counterparty = ids.get(random.nextInt(ids.size()));
    if (counterparty.equals(heldAccount)) return;
    ModelAccount held = model.accounts.get(heldAccount);
    ModelAccount other = model.accounts.get(counterparty);
    BigInteger amount = model.liveHolds.get(holdId);
    boolean modelAccepts = !held.frozen && !other.frozen;
    UUID journalId;
    try {
      journalId = ledger.captureHold(new CaptureHold(key(), holdId, counterparty, "prop"));
    } catch (LedgerException e) {
      assertThat(modelAccepts).as("capture rejected (%s) unexpectedly", e.code().wire()).isFalse();
      return;
    }
    assertThat(modelAccepts).isTrue();
    // Hold cleared, held account decreased, counterparty increased (by normal-side math).
    held.held = held.held.subtract(amount);
    model.liveHolds.remove(holdId);
    model.holdAccount.remove(holdId);
    Direction decreasing = held.normalSide == Direction.DEBIT ? Direction.CREDIT : Direction.DEBIT;
    List<PostingLine> legs =
        List.of(
            new PostingLine(heldAccount, decreasing, Money.ofMinor(amount, Asset.NGN)),
            new PostingLine(
                counterparty,
                decreasing == Direction.DEBIT ? Direction.CREDIT : Direction.DEBIT,
                Money.ofMinor(amount, Asset.NGN)));
    assertThat(model.tryApply(legs, true)).isTrue();
    model.journals.put(journalId, new ModelJournal(legs));
  }

  private void reverseRandomJournal(SplittableRandom random, Model model) {
    if (model.journals.isEmpty()) return;
    UUID journalId = pick(random, model.journals.keySet());
    boolean alreadyReversed = model.reversed.contains(journalId);
    try {
      ledger.reverse(new ReverseJournal(key(), journalId, "prop", "prop@keel"));
      assertThat(alreadyReversed).as("second reversal accepted").isFalse();
    } catch (LedgerException e) {
      assertThat(alreadyReversed)
          .as("reversal rejected (%s) unexpectedly", e.code().wire())
          .isTrue();
      return;
    }
    model.reversed.add(journalId);
    // Force-post the inverted legs into the model (reversals bypass freeze + floor).
    List<PostingLine> inverted =
        model.journals.get(journalId).legs().stream()
            .map(
                leg ->
                    new PostingLine(
                        leg.accountId(),
                        leg.direction() == Direction.DEBIT ? Direction.CREDIT : Direction.DEBIT,
                        leg.amount()))
            .toList();
    assertThat(model.tryApply(inverted, true)).isTrue();
  }

  private void toggleFreeze(SplittableRandom random, Model model, List<UUID> ids) {
    UUID account = ids.get(random.nextInt(ids.size()));
    ModelAccount m = model.accounts.get(account);
    if (m.frozen) {
      accounts.unfreeze(new UnfreezeAccount(key(), account, "prop"));
      m.frozen = false;
    } else {
      accounts.freeze(new FreezeAccount(key(), account, "prop"));
      m.frozen = true;
    }
  }

  private void assertInvariants(Model model, List<UUID> ids, int sequenceIndex) {
    // I-2 conservation across this closed system: debit-normal totals == credit-normal totals.
    BigInteger debitNormal = BigInteger.ZERO;
    BigInteger creditNormal = BigInteger.ZERO;
    for (Map.Entry<UUID, ModelAccount> e : model.accounts.entrySet()) {
      if (e.getValue().normalSide == Direction.DEBIT) {
        debitNormal = debitNormal.add(e.getValue().posted);
      } else {
        creditNormal = creditNormal.add(e.getValue().posted);
      }
    }
    assertThat(debitNormal)
        .as("conservation broken in sequence %s", sequenceIndex)
        .isEqualTo(creditNormal);

    for (UUID id : ids) {
      ModelAccount m = model.accounts.get(id);
      // I-3: DB == model == fold(postings).
      Map<String, Object> balance =
          jdbc.queryForMap(
              "SELECT posted_minor, hold_minor FROM ledger_balance WHERE account_id = ?", id);
      assertThat(((BigDecimal) balance.get("posted_minor")).toBigInteger())
          .as("posted balance diverged from model for %s", id)
          .isEqualTo(m.posted);
      assertThat(((BigDecimal) balance.get("hold_minor")).toBigInteger())
          .as("held balance diverged from model for %s", id)
          .isEqualTo(m.held);
      BigInteger fold =
          jdbc.queryForObject(
                  """
                  SELECT COALESCE(SUM(CASE WHEN p.direction = a.normal_side THEN p.amount_minor
                                           ELSE -p.amount_minor END), 0)
                  FROM ledger_posting p JOIN ledger_account a ON a.account_id = p.account_id
                  WHERE p.account_id = ?
                  """,
                  BigDecimal.class,
                  id)
              .toBigInteger();
      assertThat(fold).as("materialised balance is not the fold for %s", id).isEqualTo(m.posted);

      // I-7: per-account sequences are exactly 1..n.
      Map<String, Object> seq =
          jdbc.queryForMap(
              "SELECT COUNT(*) AS cnt, COALESCE(MAX(sequence),0) AS max_seq,"
                  + " COALESCE(MIN(sequence),1) AS min_seq"
                  + " FROM ledger_posting WHERE account_id = ?",
              id);
      assertThat(((Number) seq.get("max_seq")).longValue())
          .isEqualTo(((Number) seq.get("cnt")).longValue());
      assertThat(((Number) seq.get("min_seq")).longValue()).isEqualTo(1L);
    }

    // I-6: posted history cannot be mutated, even by this privileged test connection.
    assertThatThrownBy(() -> jdbc.update("UPDATE ledger_event SET version = 99 WHERE 1 = 1"))
        .hasMessageContaining("append-only");
  }

  private static UUID pick(SplittableRandom random, Set<UUID> set) {
    int index = random.nextInt(set.size());
    return set.stream().skip(index).findFirst().orElseThrow();
  }

  private static String key() {
    return UUID.randomUUID().toString();
  }
}
