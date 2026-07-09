package io.factorialsystems.keel.app.core.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import io.factorialsystems.keel.app.core.AbstractLedgerIT;
import io.factorialsystems.keel.app.core.recon.DailyRebuildJob;
import io.factorialsystems.keel.app.core.recon.TripwireJob;
import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.LedgerAccountService;
import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.ledger.command.OpenAccount;
import io.factorialsystems.keel.ledger.command.PlaceHold;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.Money;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * FR-2.9.2/2.9.3: a clean ledger reconciles to zero variance; injected drift (a manual balance
 * mutation - balances are the one mutable projection) is caught by both the full rebuild and the
 * tripwire.
 */
@ActiveProfiles("recon")
class LedgerReconciliationIT extends AbstractLedgerIT {

  static {
    // Same minimal catalog fixture as the relay IT (harmless if it already exists).
    try (var c =
            java.sql.DriverManager.getConnection(
                PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
        var st = c.createStatement()) {
      st.execute("CREATE SCHEMA IF NOT EXISTS catalog");
      st.execute(
          "CREATE TABLE IF NOT EXISTS catalog.tenant (tenant_id UUID PRIMARY KEY,"
              + " schema_name TEXT NOT NULL, state TEXT NOT NULL,"
              + " created_at TIMESTAMPTZ NOT NULL DEFAULT now())");
      st.execute(
          "INSERT INTO catalog.tenant (tenant_id, schema_name, state) VALUES"
              + " ('00000000-0000-0000-0000-000000000001', '"
              + SCHEMA
              + "', 'ACTIVE') ON CONFLICT (tenant_id) DO NOTHING");
    } catch (Exception e) {
      throw new IllegalStateException("catalog fixture failed", e);
    }
  }

  @Autowired DailyRebuildJob rebuild;
  @Autowired TripwireJob tripwire;
  @Autowired LedgerService ledger;
  @Autowired LedgerAccountService accounts;
  @Autowired JdbcTemplate jdbc;

  private static String key() {
    return UUID.randomUUID().toString();
  }

  @Test
  void cleanLedgerReconcilesToZeroVarianceAndInjectedDriftIsCaught() {
    UUID cash =
        accounts.open(
            new OpenAccount(key(), "DN-" + UUID.randomUUID(), "t", "NGN", Direction.DEBIT, null));
    UUID deposit =
        accounts.open(
            new OpenAccount(key(), "DN-" + UUID.randomUUID(), "t", "NGN", Direction.CREDIT, null));
    ledger.post(
        new PostJournal(
            key(),
            "fund",
            null,
            List.of(
                new PostingLine(cash, Direction.DEBIT, Money.ofMinor(10_000, Asset.NGN)),
                new PostingLine(deposit, Direction.CREDIT, Money.ofMinor(10_000, Asset.NGN)))));
    ledger.placeHold(new PlaceHold(key(), deposit, Money.ofMinor(2_000, Asset.NGN), "auth", null));

    // Clean state: both checks report zero variance (NFR-2.4: the target is exactly 0).
    assertThat(rebuild.rebuildOne(TENANT_ID)).isZero();
    assertThat(tripwire.checkOne(TENANT_ID)).isZero();

    // Inject drift the way a bug would: mutate the one mutable projection.
    jdbc.update(
        "UPDATE ledger_balance SET posted_minor = posted_minor + 1 WHERE account_id = ?", deposit);
    assertThat(rebuild.rebuildOne(TENANT_ID)).isGreaterThanOrEqualTo(1);
    assertThat(tripwire.checkOne(TENANT_ID)).isGreaterThanOrEqualTo(1);

    // Restore and prove it goes quiet again.
    jdbc.update(
        "UPDATE ledger_balance SET posted_minor = posted_minor - 1 WHERE account_id = ?", deposit);
    assertThat(rebuild.rebuildOne(TENANT_ID)).isZero();
    assertThat(tripwire.checkOne(TENANT_ID)).isZero();

    // Hold-side drift is caught by the rebuild too.
    jdbc.update(
        "UPDATE ledger_balance SET hold_minor = hold_minor + 5 WHERE account_id = ?", deposit);
    assertThat(rebuild.rebuildOne(TENANT_ID)).isGreaterThanOrEqualTo(1);
    jdbc.update(
        "UPDATE ledger_balance SET hold_minor = hold_minor - 5 WHERE account_id = ?", deposit);

    // The full multi-tenant sweep also runs clean end-to-end (iterator + context pinning).
    rebuild.rebuildAllTenants();
    tripwire.checkAllTenants();
  }
}
