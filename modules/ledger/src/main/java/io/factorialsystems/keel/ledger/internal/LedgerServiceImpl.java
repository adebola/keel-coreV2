package io.factorialsystems.keel.ledger.internal;

import io.factorialsystems.keel.idempotency.IdempotencyKey;
import io.factorialsystems.keel.idempotency.IdempotencyStore;
import io.factorialsystems.keel.ledger.AccountState;
import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.LedgerErrorCode;
import io.factorialsystems.keel.ledger.LedgerException;
import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.ledger.command.CaptureHold;
import io.factorialsystems.keel.ledger.command.PlaceHold;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.ledger.command.ReleaseHold;
import io.factorialsystems.keel.ledger.command.ReverseJournal;
import io.factorialsystems.keel.ledger.event.HoldCaptured;
import io.factorialsystems.keel.ledger.event.HoldPlaced;
import io.factorialsystems.keel.ledger.event.HoldReleased;
import io.factorialsystems.keel.ledger.event.JournalPosted;
import io.factorialsystems.keel.ledger.event.JournalReversed;
import io.factorialsystems.keel.ledger.event.PostingLeg;
import io.factorialsystems.keel.ledger.internal.persistence.AccountRow;
import io.factorialsystems.keel.ledger.internal.persistence.BalanceRow;
import io.factorialsystems.keel.ledger.internal.persistence.HoldRow;
import io.factorialsystems.keel.ledger.internal.persistence.JournalRow;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerAccountMapper;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerAssetMapper;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerBalanceMapper;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerHoldMapper;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerJournalMapper;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerPostingMapper;
import io.factorialsystems.keel.ledger.internal.persistence.PostingRow;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.AssetClass;
import io.factorialsystems.keel.money.Money;
import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The posting engine. One transaction per command (FR-2.3.4): validate shape, reserve the
 * idempotency key, lock balance rows one-at-a-time in ascending account-id order (FR-2.8.3),
 * validate account state / asset / availability against the locked rows, allocate gap-free
 * per-account sequences (FR-2.8.4), then write journal + postings + balances + event + outbox.
 */
@Service
@Transactional
class LedgerServiceImpl implements LedgerService {

  private final LedgerAccountMapper accounts;
  private final LedgerBalanceMapper balances;
  private final LedgerJournalMapper journals;
  private final LedgerPostingMapper postings;
  private final LedgerHoldMapper holds;
  private final LedgerAssetMapper assets;
  private final IdempotencyStore idempotency;
  private final LedgerEventAppender appender;
  private final Clock clock;

  LedgerServiceImpl(
      LedgerAccountMapper accounts,
      LedgerBalanceMapper balances,
      LedgerJournalMapper journals,
      LedgerPostingMapper postings,
      LedgerHoldMapper holds,
      LedgerAssetMapper assets,
      IdempotencyStore idempotency,
      LedgerEventAppender appender,
      Clock clock) {
    this.accounts = accounts;
    this.balances = balances;
    this.journals = journals;
    this.postings = postings;
    this.holds = holds;
    this.assets = assets;
    this.idempotency = idempotency;
    this.appender = appender;
    this.clock = clock;
  }

  @Override
  public UUID post(PostJournal command) {
    // 1. Pure shape validation - no side effects yet (FR-2.2.1/3/5).
    JournalValidator.validate(command.postings());

    // 2. Reserve the idempotency key; a replay returns the stored journal id (FR-2.8.1/2).
    UUID journalId = UUID.randomUUID();
    String stored =
        idempotency.reserve(
            new IdempotencyKey(command.idempotencyKey()),
            RequestHashes.of(command),
            journalId.toString());

    if (!stored.equals(journalId.toString())) {
      return UUID.fromString(stored);
    }

    UUID correlationId = command.correlationId() != null ? command.correlationId() : journalId;
    UUID postedEventId = UUID.randomUUID();
    Instant postedAt = Instant.now(clock);

    // 3-9. Lock, validate, sequence, write.
    List<PostingLeg> legs =
        writeJournal(
            journalId,
            correlationId,
            null,
            postedEventId,
            command.description(),
            command.postings(),
            false,
            true,
            postedAt);

    // 10. Event store + outbox, same transaction.
    appender.append(
        postedEventId,
        JournalPosted.TYPE,
        JournalPosted.VERSION,
        postedAt,
        correlationId,
        null,
        new JournalPosted(journalId, correlationId, command.description(), legs));
    return journalId;
  }

  @Override
  public UUID reverse(ReverseJournal command) {
    Objects.requireNonNull(command.journalId(), "journalId");

    UUID reversalId = UUID.randomUUID();
    String stored =
        idempotency.reserve(
            new IdempotencyKey(command.idempotencyKey()),
            RequestHashes.of(command),
            reversalId.toString());
    if (!stored.equals(reversalId.toString())) {
      return UUID.fromString(stored);
    }

    JournalRow original = journals.findById(command.journalId());
    if (original == null) {
      throw new LedgerException(
          LedgerErrorCode.JOURNAL_NOT_FOUND,
          "no such journal",
          Map.of("journalId", command.journalId()));
    }
    if (journals.findReversalOf(original.journalId()) != null) {
      throw alreadyReversed(original.journalId());
    }

    // Invert the original legs: same accounts and amounts, DEBIT <-> CREDIT (FR-2.7.1).
    List<PostingRow> originalLegs = postings.findByJournal(original.journalId());
    LedgerAssetMapper.AssetRow assetRow = assets.findByCode(originalLegs.get(0).assetCode());
    Asset asset =
        new Asset(assetRow.code(), AssetClass.valueOf(assetRow.assetClass()), assetRow.scale());
    List<PostingLine> inverted =
        originalLegs.stream()
            .map(
                row ->
                    new PostingLine(
                        row.accountId(),
                        "DEBIT".equals(row.direction()) ? Direction.CREDIT : Direction.DEBIT,
                        Money.ofMinor(row.amountMinor(), asset)))
            .toList();

    UUID reversedEventId = UUID.randomUUID();
    Instant postedAt = Instant.now(clock);
    List<PostingLeg> eventLegs;
    try {
      // Force-post: FROZEN accounts accept reversals (FR-2.1.3) and the availability floor does
      // not apply - reversal is the only correction mechanism, so it must never be rejectable
      // for insufficient funds. The resulting negative balance is a real, visible receivable.
      eventLegs =
          writeJournal(
              reversalId,
              original.correlationId(),
              original.journalId(),
              reversedEventId,
              command.reason(),
              inverted,
              true,
              false,
              postedAt);
    } catch (org.springframework.dao.DuplicateKeyException e) {
      // Lost the race on the partial unique index over (reverses): someone else reversed first.
      throw alreadyReversed(original.journalId());
    }
    appender.append(
        reversedEventId,
        JournalReversed.TYPE,
        JournalReversed.VERSION,
        postedAt,
        original.correlationId(),
        original.postedEventId(),
        new JournalReversed(
            reversalId, original.journalId(), command.reason(), command.actor(), eventLegs));
    return reversalId;
  }

  private LedgerException alreadyReversed(UUID journalId) {
    return new LedgerException(
        LedgerErrorCode.ALREADY_REVERSED,
        "journal was already reversed",
        Map.of("journalId", journalId));
  }

  @Override
  public UUID placeHold(PlaceHold command) {
    Objects.requireNonNull(command.accountId(), "accountId");
    Objects.requireNonNull(command.amount(), "amount");
    if (command.amount().minorUnits().signum() <= 0) {
      throw new LedgerException(
          LedgerErrorCode.NEGATIVE_AMOUNT,
          "hold amount must be positive",
          Map.of("amountMinor", command.amount().minorUnits()));
    }

    UUID holdId = UUID.randomUUID();
    String stored =
        idempotency.reserve(
            new IdempotencyKey(command.idempotencyKey()),
            RequestHashes.of(command),
            holdId.toString());
    if (!stored.equals(holdId.toString())) {
      return UUID.fromString(stored);
    }

    AccountWork w = lockAccount(command.accountId(), false);
    if (!w.account.assetCode().equals(command.amount().asset().code())) {
      throw new LedgerException(
          LedgerErrorCode.MISMATCHED_ASSET,
          "hold asset differs from the account's fixed asset",
          Map.of(
              "accountId", command.accountId(),
              "accountAsset", w.account.assetCode(),
              "holdAsset", command.amount().asset().code()));
    }
    // A hold reduces availability without touching posted balance (FR-2.6.1).
    AvailabilityRule.check(
        command.accountId(),
        w.balance.postedMinor(),
        w.balance.holdMinor().add(command.amount().minorUnits()),
        w.account.overdraftFloorMinor());

    Instant placedAt = Instant.now(clock);
    UUID correlationId = command.correlationId() != null ? command.correlationId() : holdId;
    holds.insert(
        new HoldRow(
            holdId,
            command.accountId(),
            command.amount().minorUnits(),
            command.amount().asset().code(),
            "PLACED",
            command.reason(),
            correlationId,
            placedAt));
    balances.applyHoldDelta(command.accountId(), command.amount().minorUnits());
    appender.append(
        UUID.randomUUID(),
        HoldPlaced.TYPE,
        HoldPlaced.VERSION,
        placedAt,
        correlationId,
        null,
        new HoldPlaced(
            holdId,
            command.accountId(),
            command.amount().minorUnits(),
            command.amount().asset().code(),
            command.reason(),
            correlationId));
    return holdId;
  }

  @Override
  public void releaseHold(ReleaseHold command) {
    IdempotencyKey key = new IdempotencyKey(command.idempotencyKey());
    String hash = RequestHashes.of(command);
    if (idempotency.findOutcome(key, hash).isPresent()) {
      return; // replay
    }

    HoldRow hold = holds.findById(command.holdId());
    if (hold == null) {
      throw new LedgerException(
          LedgerErrorCode.HOLD_NOT_FOUND, "no such hold", Map.of("holdId", command.holdId()));
    }
    // Lock order everywhere: balance row first, then the hold row.
    lockAccount(hold.accountId(), true);
    if (holds.markReleased(command.holdId()) == 0) {
      throw holdConflict(command.holdId());
    }
    balances.applyHoldDelta(hold.accountId(), hold.amountMinor().negate());
    appender.append(
        UUID.randomUUID(),
        HoldReleased.TYPE,
        HoldReleased.VERSION,
        Instant.now(clock),
        hold.correlationId(),
        null,
        new HoldReleased(
            hold.holdId(),
            hold.accountId(),
            hold.amountMinor(),
            hold.assetCode(),
            command.reason()));
    idempotency.record(key, hash, "done");
  }

  @Override
  public UUID captureHold(CaptureHold command) {
    Objects.requireNonNull(command.counterpartyAccountId(), "counterpartyAccountId");

    UUID journalId = UUID.randomUUID();
    String stored =
        idempotency.reserve(
            new IdempotencyKey(command.idempotencyKey()),
            RequestHashes.of(command),
            journalId.toString());
    if (!stored.equals(journalId.toString())) {
      return UUID.fromString(stored);
    }

    HoldRow hold = holds.findById(command.holdId());
    if (hold == null) {
      throw new LedgerException(
          LedgerErrorCode.HOLD_NOT_FOUND, "no such hold", Map.of("holdId", command.holdId()));
    }
    // Lock both balances in ascending account-id order, then the hold row.
    List<UUID> ids =
        java.util.stream.Stream.of(hold.accountId(), command.counterpartyAccountId())
            .distinct()
            .sorted()
            .toList();
    Map<UUID, AccountWork> locked = new LinkedHashMap<>();
    for (UUID id : ids) {
      locked.put(id, lockAccount(id, false));
    }
    HoldRow current = holds.lockById(command.holdId());
    if (current == null || !"PLACED".equals(current.state())) {
      throw holdConflict(command.holdId());
    }
    // Clear the hold, then post: net availability is unchanged, so a capture always succeeds
    // where the hold guaranteed the funds (FR-2.6.3).
    balances.applyHoldDelta(hold.accountId(), hold.amountMinor().negate());

    AccountWork held = locked.get(hold.accountId());
    Asset asset =
        new Asset(
            held.account.assetCode(),
            AssetClass.valueOf(held.account.assetClass()),
            held.account.scale());
    Money amount = Money.ofMinor(hold.amountMinor(), asset);
    // The held account moves in the direction that DECREASES it; the counterparty opposite.
    Direction heldNormal = Direction.valueOf(held.account.normalSide());
    Direction decreasing = heldNormal == Direction.DEBIT ? Direction.CREDIT : Direction.DEBIT;
    Direction increasing = heldNormal;
    List<PostingLine> legs =
        List.of(
            new PostingLine(hold.accountId(), decreasing, amount),
            new PostingLine(command.counterpartyAccountId(), increasing, amount));
    JournalValidator.validate(legs);

    UUID correlationId = hold.correlationId() != null ? hold.correlationId() : journalId;
    UUID postedEventId = UUID.randomUUID();
    Instant postedAt = Instant.now(clock);
    // Force-post (no availability check): the hold WAS the availability gate, taken at placement.
    // If a force-posted reversal has since consumed the reserved funds, the capture still honours
    // the committed authorisation and the shortfall shows as a visible negative balance -
    // rejecting here would strand a settlement that already happened externally. (Found by the
    // invariant property suite; flagged for SME sign-off with the other availability rules.)
    List<PostingLeg> eventLegs =
        writeJournal(
            journalId,
            correlationId,
            null,
            postedEventId,
            command.description(),
            legs,
            false,
            false,
            postedAt);
    // The journal row now exists, so the FK on capture_journal_id is satisfiable.
    if (holds.markCaptured(command.holdId(), journalId) == 0) {
      throw holdConflict(command.holdId());
    }
    appender.append(
        postedEventId,
        JournalPosted.TYPE,
        JournalPosted.VERSION,
        postedAt,
        correlationId,
        null,
        new JournalPosted(journalId, correlationId, command.description(), eventLegs));
    appender.append(
        UUID.randomUUID(),
        HoldCaptured.TYPE,
        HoldCaptured.VERSION,
        postedAt,
        correlationId,
        postedEventId,
        new HoldCaptured(
            hold.holdId(), hold.accountId(), hold.amountMinor(), hold.assetCode(), journalId));
    return journalId;
  }

  /** Locks the account's balance row and loads its metadata; names the state conflict if any. */
  private AccountWork lockAccount(UUID accountId, boolean allowFrozen) {
    BalanceRow balance = balances.lockByAccountId(accountId);
    if (balance == null) {
      throw new LedgerException(
          LedgerErrorCode.ACCOUNT_NOT_OPEN,
          "account does not exist",
          Map.of("accountId", accountId));
    }
    AccountRow account = accounts.findById(accountId);
    AccountState state = AccountState.valueOf(account.state());
    if (state == AccountState.CLOSED) {
      throw new LedgerException(
          LedgerErrorCode.ACCOUNT_CLOSED, "account is closed", Map.of("accountId", accountId));
    }
    if (state == AccountState.FROZEN && !allowFrozen) {
      throw new LedgerException(
          LedgerErrorCode.ACCOUNT_FROZEN, "account is frozen", Map.of("accountId", accountId));
    }
    return new AccountWork(account, balance);
  }

  /** Names the exact hold conflict after a guarded transition matched 0 rows. */
  private LedgerException holdConflict(UUID holdId) {
    HoldRow current = holds.findById(holdId);
    if (current == null) {
      return new LedgerException(
          LedgerErrorCode.HOLD_NOT_FOUND, "no such hold", Map.of("holdId", holdId));
    }
    return switch (current.state()) {
      case "RELEASED" ->
          new LedgerException(
              LedgerErrorCode.HOLD_ALREADY_RELEASED,
              "hold was already released",
              Map.of("holdId", holdId));
      case "CAPTURED" ->
          new LedgerException(
              LedgerErrorCode.HOLD_ALREADY_CAPTURED,
              "hold was already captured",
              Map.of("holdId", holdId));
      default ->
          new LedgerException(
              LedgerErrorCode.HOLD_NOT_FOUND,
              "hold in unexpected state",
              Map.of("holdId", holdId, "state", current.state()));
    };
  }

  /** Per-account mutable state accumulated while walking the journal's legs. */
  private static final class AccountWork {
    final AccountRow account;
    final BalanceRow balance;
    BigInteger running;
    long sequence;

    AccountWork(AccountRow account, BalanceRow balance) {
      this.account = account;
      this.balance = balance;
      this.running = balance.postedMinor();
      this.sequence = balance.lastSequence();
    }
  }

  /**
   * The shared journal write pipeline (steps 3-9 of the transaction script). Locks each account's
   * balance row in ascending account-id order, validates state and asset against the locked rows,
   * computes per-leg running balances and gap-free sequences, enforces availability (unless
   * force-posting a reversal), then inserts the journal + postings and updates the balances.
   * Returns the event legs for the caller's event payload.
   */
  List<PostingLeg> writeJournal(
      UUID journalId,
      UUID correlationId,
      UUID reverses,
      UUID postedEventId,
      String description,
      List<PostingLine> journalLegs,
      boolean allowFrozen,
      boolean enforceAvailability,
      Instant postedAt) {

    // 3. Lock balance rows: one SELECT ... FOR UPDATE per account, ascending account-id order
    //    (deterministic lock order = no deadlocks; an IN-list FOR UPDATE locks in plan order).
    List<UUID> accountIds =
        journalLegs.stream().map(PostingLine::accountId).distinct().sorted().toList();
    Map<UUID, AccountWork> work = new LinkedHashMap<>();
    for (UUID accountId : accountIds) {
      BalanceRow balance = balances.lockByAccountId(accountId);
      if (balance == null) {
        throw new LedgerException(
            LedgerErrorCode.ACCOUNT_NOT_OPEN,
            "account does not exist",
            Map.of("accountId", accountId));
      }
      AccountRow account = accounts.findById(accountId);
      work.put(accountId, new AccountWork(account, balance));
    }

    // 4. Validate account state and asset against the locked rows (FR-2.1.2/3/4).
    for (AccountWork w : work.values()) {
      AccountState state = AccountState.valueOf(w.account.state());
      if (state == AccountState.CLOSED) {
        throw new LedgerException(
            LedgerErrorCode.ACCOUNT_CLOSED,
            "account is closed",
            Map.of("accountId", w.account.accountId()));
      }
      if (state == AccountState.FROZEN && !allowFrozen) {
        throw new LedgerException(
            LedgerErrorCode.ACCOUNT_FROZEN,
            "account is frozen",
            Map.of("accountId", w.account.accountId()));
      }
    }
    for (PostingLine leg : journalLegs) {
      AccountRow account = work.get(leg.accountId()).account;
      if (!account.assetCode().equals(leg.amount().asset().code())) {
        throw new LedgerException(
            LedgerErrorCode.MISMATCHED_ASSET,
            "posting asset differs from the account's fixed asset",
            Map.of(
                "accountId", leg.accountId(),
                "accountAsset", account.assetCode(),
                "postingAsset", leg.amount().asset().code()));
      }
    }

    // 5-6. Compute per-leg running balances and allocate gap-free sequences (FR-2.2.4, FR-2.8.4).
    List<PostingRow> rows = new ArrayList<>(journalLegs.size());
    List<PostingLeg> eventLegs = new ArrayList<>(journalLegs.size());
    for (PostingLine leg : journalLegs) {
      AccountWork w = work.get(leg.accountId());
      BigInteger delta =
          JournalValidator.signedDelta(
              leg.direction(),
              Direction.valueOf(w.account.normalSide()),
              leg.amount().minorUnits());
      w.running = w.running.add(delta);
      w.sequence++;
      rows.add(
          new PostingRow(
              UUID.randomUUID(),
              journalId,
              leg.accountId(),
              leg.direction().name(),
              leg.amount().minorUnits(),
              leg.amount().asset().code(),
              w.running,
              w.sequence,
              postedAt));
      eventLegs.add(
          new PostingLeg(
              leg.accountId(),
              leg.direction().name(),
              leg.amount().minorUnits(),
              leg.amount().asset().code(),
              w.sequence,
              w.running));
    }

    // Availability is checked on the journal's final effect, only where posted balance decreases
    // (a credit must always be acceptable, even into an already-overdrawn account).
    if (enforceAvailability) {
      for (AccountWork w : work.values()) {
        if (w.running.compareTo(w.balance.postedMinor()) < 0) {
          AvailabilityRule.check(
              w.account.accountId(),
              w.running,
              w.balance.holdMinor(),
              w.account.overdraftFloorMinor());
        }
      }
    }

    // 7-9. Write journal, postings, balances.
    journals.insert(
        new JournalRow(
            journalId,
            correlationId,
            reverses,
            postedEventId,
            description,
            postedAt,
            journalHash(journalId, correlationId, reverses, postedAt, eventLegs)));
    for (PostingRow row : rows) {
      postings.insert(row);
    }
    for (AccountWork w : work.values()) {
      balances.applyPosting(w.account.accountId(), w.running, w.sequence);
    }
    return eventLegs;
  }

  /** Entry hash (FR-2.3.5): SHA-256 over the journal's canonical content. */
  private static String journalHash(
      UUID journalId, UUID correlationId, UUID reverses, Instant postedAt, List<PostingLeg> legs) {
    String canonicalLegs =
        legs.stream()
            .map(
                l ->
                    l.accountId()
                        + ","
                        + l.direction()
                        + ","
                        + l.amountMinor()
                        + ","
                        + l.assetCode()
                        + ","
                        + l.sequence()
                        + ","
                        + l.balanceAfterMinor())
            .collect(Collectors.joining(";"));
    return Hashing.sha256Hex(
        journalId + "|" + correlationId + "|" + reverses + "|" + postedAt + "|" + canonicalLegs);
  }
}
