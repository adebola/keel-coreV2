package io.factorialsystems.keel.ledger.internal;

import io.factorialsystems.keel.events.DomainEvent;
import io.factorialsystems.keel.idempotency.IdempotencyKey;
import io.factorialsystems.keel.idempotency.IdempotencyStore;
import io.factorialsystems.keel.ledger.AccountState;
import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.LedgerAccount;
import io.factorialsystems.keel.ledger.LedgerAccountService;
import io.factorialsystems.keel.ledger.LedgerErrorCode;
import io.factorialsystems.keel.ledger.LedgerException;
import io.factorialsystems.keel.ledger.command.CloseAccount;
import io.factorialsystems.keel.ledger.command.FreezeAccount;
import io.factorialsystems.keel.ledger.command.OpenAccount;
import io.factorialsystems.keel.ledger.command.UnfreezeAccount;
import io.factorialsystems.keel.ledger.event.AccountClosed;
import io.factorialsystems.keel.ledger.event.AccountFrozen;
import io.factorialsystems.keel.ledger.event.AccountOpened;
import io.factorialsystems.keel.ledger.event.AccountUnfrozen;
import io.factorialsystems.keel.ledger.internal.persistence.AccountRow;
import io.factorialsystems.keel.ledger.internal.persistence.BalanceRow;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerAccountMapper;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerAssetMapper;
import io.factorialsystems.keel.ledger.internal.persistence.LedgerBalanceMapper;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.AssetClass;
import io.factorialsystems.keel.money.Money;
import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Account lifecycle (FR-2.1): OPEN -> FROZEN (reversible) -> CLOSED, transitions as compare-and-set
 * updates so a lost race maps to the exact conflict code. Every write appends its taxonomy event
 * and outbox row in the same transaction.
 */
@Service
@Transactional
class LedgerAccountServiceImpl implements LedgerAccountService {

  private final LedgerAccountMapper accounts;
  private final LedgerBalanceMapper balances;
  private final LedgerAssetMapper assets;
  private final IdempotencyStore idempotency;
  private final LedgerEventAppender appender;
  private final Clock clock;

  LedgerAccountServiceImpl(
      LedgerAccountMapper accounts,
      LedgerBalanceMapper balances,
      LedgerAssetMapper assets,
      IdempotencyStore idempotency,
      LedgerEventAppender appender,
      Clock clock) {
    this.accounts = accounts;
    this.balances = balances;
    this.assets = assets;
    this.idempotency = idempotency;
    this.appender = appender;
    this.clock = clock;
  }

  @Override
  public UUID open(OpenAccount command) {
    Objects.requireNonNull(command.displayNumber(), "displayNumber");
    Objects.requireNonNull(command.classification(), "classification");
    Objects.requireNonNull(command.normalSide(), "normalSide");
    Asset asset =
        findAsset(command.assetCode())
            .orElseThrow(
                () ->
                    new LedgerException(
                        LedgerErrorCode.MISMATCHED_ASSET,
                        "unknown asset code: not in this tenant's registry",
                        Map.of("assetCode", String.valueOf(command.assetCode()))));
    BigInteger floor =
        command.overdraftFloorMinor() == null ? BigInteger.ZERO : command.overdraftFloorMinor();
    if (floor.signum() < 0) {
      throw new LedgerException(
          LedgerErrorCode.NEGATIVE_AMOUNT,
          "overdraft floor is a non-negative magnitude",
          Map.of("overdraftFloorMinor", floor));
    }

    UUID accountId = UUID.randomUUID();
    String stored =
        idempotency.reserve(
            new IdempotencyKey(command.idempotencyKey()),
            RequestHashes.of(command),
            accountId.toString());
    if (!stored.equals(accountId.toString())) {
      return UUID.fromString(stored); // replay: the account already opened under this key
    }

    accounts.insert(
        accountId,
        command.displayNumber(),
        command.classification(),
        asset.code(),
        command.normalSide().name(),
        floor);
    balances.insert(accountId, asset.code());
    append(
        accountId,
        AccountOpened.TYPE,
        AccountOpened.VERSION,
        new AccountOpened(
            accountId,
            command.displayNumber(),
            command.classification(),
            asset.code(),
            command.normalSide().name(),
            floor));
    return accountId;
  }

  @Override
  public void freeze(FreezeAccount command) {
    runOnce(
        command.idempotencyKey(),
        RequestHashes.of(command),
        () -> {
          transition(command.accountId(), AccountState.OPEN, AccountState.FROZEN);
          append(
              command.accountId(),
              AccountFrozen.TYPE,
              AccountFrozen.VERSION,
              new AccountFrozen(command.accountId(), command.reason()));
        });
  }

  @Override
  public void unfreeze(UnfreezeAccount command) {
    runOnce(
        command.idempotencyKey(),
        RequestHashes.of(command),
        () -> {
          transition(command.accountId(), AccountState.FROZEN, AccountState.OPEN);
          append(
              command.accountId(),
              AccountUnfrozen.TYPE,
              AccountUnfrozen.VERSION,
              new AccountUnfrozen(command.accountId(), command.reason()));
        });
  }

  @Override
  public void close(CloseAccount command) {
    runOnce(
        command.idempotencyKey(),
        RequestHashes.of(command),
        () -> {
          // Lock the balance row so a concurrent posting cannot slip in between the zero-balance
          // check and the state flip.
          BalanceRow balance = balances.lockByAccountId(command.accountId());
          if (balance == null) {
            throw notOpen(command.accountId());
          }
          if (balance.postedMinor().signum() != 0 || balance.holdMinor().signum() != 0) {
            throw new LedgerException(
                LedgerErrorCode.NON_ZERO_BALANCE_ON_CLOSE,
                "an account closes only at zero posted balance with no live holds",
                Map.of(
                    "accountId", command.accountId(),
                    "postedMinor", balance.postedMinor(),
                    "holdMinor", balance.holdMinor()));
          }
          int updated =
              accounts.updateState(
                  command.accountId(), AccountState.OPEN.name(), AccountState.CLOSED.name());
          if (updated == 0) {
            updated =
                accounts.updateState(
                    command.accountId(), AccountState.FROZEN.name(), AccountState.CLOSED.name());
          }
          if (updated == 0) {
            throw conflictForCurrentState(command.accountId());
          }
          append(
              command.accountId(),
              AccountClosed.TYPE,
              AccountClosed.VERSION,
              new AccountClosed(command.accountId(), command.reason()));
        });
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<LedgerAccount> find(UUID accountId) {
    AccountRow row = accounts.findById(accountId);
    if (row == null) {
      return Optional.empty();
    }
    Asset asset = new Asset(row.assetCode(), AssetClass.valueOf(row.assetClass()), row.scale());
    return Optional.of(
        new LedgerAccount(
            row.accountId(),
            row.displayNumber(),
            row.classification(),
            asset,
            Direction.valueOf(row.normalSide()),
            AccountState.valueOf(row.state()),
            Money.ofMinor(row.overdraftFloorMinor(), asset),
            row.createdAt()));
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Asset> findAsset(String code) {
    LedgerAssetMapper.AssetRow row = code == null ? null : assets.findByCode(code);
    return row == null
        ? Optional.empty()
        : Optional.of(new Asset(row.code(), AssetClass.valueOf(row.assetClass()), row.scale()));
  }

  private void transition(UUID accountId, AccountState from, AccountState to) {
    // Serialise against the posting engine: postings hold this row's lock while they validate
    // account state, so a state flip cannot interleave with an in-flight journal.
    if (balances.lockByAccountId(accountId) == null) {
      throw notOpen(accountId);
    }
    if (accounts.updateState(accountId, from.name(), to.name()) == 0) {
      throw conflictForCurrentState(accountId);
    }
  }

  /** Names the exact conflict from the account's current state (or absence). */
  private LedgerException conflictForCurrentState(UUID accountId) {
    String state = accounts.findState(accountId);
    if (state == null) {
      return notOpen(accountId);
    }
    return switch (AccountState.valueOf(state)) {
      case FROZEN ->
          new LedgerException(
              LedgerErrorCode.ACCOUNT_FROZEN, "account is frozen", Map.of("accountId", accountId));
      case CLOSED ->
          new LedgerException(
              LedgerErrorCode.ACCOUNT_CLOSED, "account is closed", Map.of("accountId", accountId));
      case OPEN -> notOpen(accountId); // e.g. unfreeze of an account that is not frozen
    };
  }

  private LedgerException notOpen(UUID accountId) {
    return new LedgerException(
        LedgerErrorCode.ACCOUNT_NOT_OPEN,
        "account does not exist or is not in the required state",
        Map.of("accountId", accountId));
  }

  private void runOnce(String idempotencyKey, String requestHash, Runnable action) {
    IdempotencyKey key = new IdempotencyKey(idempotencyKey);
    if (idempotency.findOutcome(key, requestHash).isPresent()) {
      return;
    }
    action.run();
    idempotency.record(key, requestHash, "done");
  }

  private void append(UUID accountId, String type, int version, DomainEvent payload) {
    Instant now = Instant.now(clock);
    appender.append(UUID.randomUUID(), type, version, now, accountId, null, payload);
  }
}
