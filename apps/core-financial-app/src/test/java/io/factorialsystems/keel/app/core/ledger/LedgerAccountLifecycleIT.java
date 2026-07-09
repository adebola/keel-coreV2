package io.factorialsystems.keel.app.core.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.factorialsystems.keel.app.core.AbstractLedgerIT;
import io.factorialsystems.keel.idempotency.IdempotencyConflictException;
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
import java.math.BigInteger;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LedgerAccountLifecycleIT extends AbstractLedgerIT {

  @Autowired LedgerAccountService accounts;
  @Autowired JdbcTemplate jdbc;

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private OpenAccount openCmd(String key, String displayNumber) {
    return new OpenAccount(key, displayNumber, "customer-deposit", "NGN", Direction.CREDIT, null);
  }

  private UUID open() {
    return accounts.open(openCmd(key(), "DN-" + UUID.randomUUID()));
  }

  @Test
  void opensAnAccountFixedToOneAssetAndNormalSide() {
    UUID id = open();
    LedgerAccount account = accounts.find(id).orElseThrow();
    assertThat(account.asset().code()).isEqualTo("NGN");
    assertThat(account.normalSide()).isEqualTo(Direction.CREDIT);
    assertThat(account.state()).isEqualTo(AccountState.OPEN);
    assertThat(account.overdraftFloor().minorUnits()).isEqualTo(BigInteger.ZERO);
    // Balance projection row exists from birth; opened event + outbox row in the same tx.
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM ledger_balance WHERE account_id = ?", Integer.class, id))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM ledger_event WHERE type = 'ledger.account.opened'"
                    + " AND correlation_id = ?",
                Integer.class,
                id))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox o JOIN ledger_event e ON e.event_id = o.event_id"
                    + " WHERE e.correlation_id = ?",
                Integer.class,
                id))
        .isEqualTo(1);
  }

  @Test
  void openReplayReturnsTheSameAccountWithoutASecondInsert() {
    String key = key();
    OpenAccount cmd = openCmd(key, "DN-" + UUID.randomUUID());
    UUID first = accounts.open(cmd);
    UUID replay = accounts.open(cmd);
    assertThat(replay).isEqualTo(first);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM ledger_account WHERE account_id = ?", Integer.class, first))
        .isEqualTo(1);
  }

  @Test
  void reusedKeyWithDifferentBodyConflicts() {
    String key = key();
    accounts.open(openCmd(key, "DN-" + UUID.randomUUID()));
    assertThatThrownBy(() -> accounts.open(openCmd(key, "DN-" + UUID.randomUUID())))
        .isInstanceOf(IdempotencyConflictException.class);
  }

  @Test
  void unknownAssetIsRejected() {
    assertThatThrownBy(
            () ->
                accounts.open(
                    new OpenAccount(
                        key(), "DN-" + UUID.randomUUID(), "x", "USD", Direction.CREDIT, null)))
        .isInstanceOf(LedgerException.class)
        .matches(t -> ((LedgerException) t).code() == LedgerErrorCode.MISMATCHED_ASSET);
  }

  @Test
  void freezeIsReversibleAndEmitsEvents() {
    UUID id = open();
    accounts.freeze(new FreezeAccount(key(), id, "suspicious"));
    assertThat(accounts.find(id).orElseThrow().state()).isEqualTo(AccountState.FROZEN);
    // Freezing a frozen account names the conflict.
    assertThatThrownBy(() -> accounts.freeze(new FreezeAccount(key(), id, "again")))
        .matches(t -> ((LedgerException) t).code() == LedgerErrorCode.ACCOUNT_FROZEN);
    accounts.unfreeze(new UnfreezeAccount(key(), id, "cleared"));
    assertThat(accounts.find(id).orElseThrow().state()).isEqualTo(AccountState.OPEN);
    assertThat(
            jdbc.queryForList(
                "SELECT type FROM ledger_event WHERE correlation_id = ? ORDER BY sequence",
                String.class,
                id))
        .containsExactly(
            "ledger.account.opened", "ledger.account.frozen", "ledger.account.unfrozen");
  }

  @Test
  void closeAtZeroBalanceIsTerminal() {
    UUID id = open();
    accounts.close(new CloseAccount(key(), id, "customer left"));
    assertThat(accounts.find(id).orElseThrow().state()).isEqualTo(AccountState.CLOSED);
    // No transition out of CLOSED.
    assertThatThrownBy(() -> accounts.freeze(new FreezeAccount(key(), id, "x")))
        .matches(t -> ((LedgerException) t).code() == LedgerErrorCode.ACCOUNT_CLOSED);
    assertThatThrownBy(() -> accounts.unfreeze(new UnfreezeAccount(key(), id, "x")))
        .matches(t -> ((LedgerException) t).code() == LedgerErrorCode.ACCOUNT_CLOSED);
  }

  @Test
  void lifecycleCommandsAreIdempotentOnReplay() {
    UUID id = open();
    FreezeAccount freeze = new FreezeAccount(key(), id, "review");
    accounts.freeze(freeze);
    accounts.freeze(freeze); // replay: no-op, no error
    assertThat(accounts.find(id).orElseThrow().state()).isEqualTo(AccountState.FROZEN);
  }

  @Test
  void unfreezingAnAccountThatIsNotFrozenIsAConflict() {
    UUID id = open();
    assertThatThrownBy(() -> accounts.unfreeze(new UnfreezeAccount(key(), id, "x")))
        .matches(t -> ((LedgerException) t).code() == LedgerErrorCode.ACCOUNT_NOT_OPEN);
  }
}
