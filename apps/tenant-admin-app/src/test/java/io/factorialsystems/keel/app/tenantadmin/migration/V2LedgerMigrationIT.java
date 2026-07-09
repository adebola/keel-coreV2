package io.factorialsystems.keel.app.tenantadmin.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.factorialsystems.keel.app.tenantadmin.AbstractTenantAdminIT;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Verifies the C2 ledger DDL (V2__ledger.sql) as applied through the real per-tenant Flyway
 * timeline: table set, seeded asset registry, structural invariants (append-only trigger, negative
 * amounts, single reversal), independent of any application code.
 */
class V2LedgerMigrationIT extends AbstractTenantAdminIT {

  private static final String SCHEMA = "it_ledger_v2";
  private static JdbcTemplate jdbc;

  @BeforeAll
  static void migrateScratchSchema() {
    DriverManagerDataSource ds =
        new DriverManagerDataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
    new FlywaySchemaMigrator(ds).migrate(SCHEMA);
    jdbc = new JdbcTemplate(ds);
  }

  private static String t(String table) {
    return SCHEMA + "." + table;
  }

  @Test
  void createsAllLedgerTables() {
    List<String> tables =
        jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = ?",
            String.class,
            SCHEMA);
    assertThat(tables)
        .contains(
            "ledger_asset",
            "ledger_account",
            "ledger_event",
            "ledger_journal",
            "ledger_posting",
            "ledger_balance",
            "ledger_hold",
            "outbox",
            "idempotency_keys");
  }

  @Test
  void seedsTheAssetRegistry() {
    List<String> rows =
        jdbc.queryForList(
            "SELECT code || ':' || asset_class || ':' || scale FROM " + t("ledger_asset"),
            String.class);
    assertThat(rows).contains("NGN:FIAT:2", "eNGN:CBDC:2", "cNGN:STABLECOIN:2");
  }

  @Test
  void eventStoreIsAppendOnlyEvenForSuperuser() {
    UUID eventId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO "
            + t("ledger_event")
            + " (event_id, type, version, occurred_at, payload, hash)"
            + " VALUES (?, 'ledger.test', 1, now(), '{}'::jsonb, 'h')",
        eventId);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "UPDATE " + t("ledger_event") + " SET type = 'tampered' WHERE event_id = ?",
                    eventId))
        .hasMessageContaining("append-only");
    assertThatThrownBy(
            () -> jdbc.update("DELETE FROM " + t("ledger_event") + " WHERE event_id = ?", eventId))
        .hasMessageContaining("append-only");
  }

  @Test
  void journalAndPostingAreAppendOnly() {
    UUID accountId = openTestAccount();
    UUID journalId = insertJournal(null);
    jdbc.update(
        "INSERT INTO "
            + t("ledger_posting")
            + " (posting_id, journal_id, account_id, direction, amount_minor, asset_code,"
            + " balance_after, sequence, posted_at)"
            + " VALUES (?, ?, ?, 'CREDIT', 100, 'NGN', 100, 1, now())",
        UUID.randomUUID(),
        journalId,
        accountId);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "UPDATE " + t("ledger_posting") + " SET amount_minor = 1 WHERE journal_id = ?",
                    journalId))
        .hasMessageContaining("append-only");
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "UPDATE " + t("ledger_journal") + " SET description = 'x' WHERE journal_id = ?",
                    journalId))
        .hasMessageContaining("append-only");
  }

  @Test
  void negativePostingAmountIsStructurallyImpossible() {
    UUID accountId = openTestAccount();
    UUID journalId = insertJournal(null);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "INSERT INTO "
                        + t("ledger_posting")
                        + " (posting_id, journal_id, account_id, direction, amount_minor,"
                        + " asset_code, balance_after, sequence, posted_at)"
                        + " VALUES (?, ?, ?, 'DEBIT', -1, 'NGN', 0, 1, now())",
                    UUID.randomUUID(),
                    journalId,
                    accountId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void secondReversalOfSameJournalIsStructurallyImpossible() {
    UUID original = insertJournal(null);
    insertJournal(original); // first reversal: fine
    assertThatThrownBy(() -> insertJournal(original)) // second reversal: unique violation
        .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
  }

  private UUID openTestAccount() {
    UUID accountId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO "
            + t("ledger_account")
            + " (account_id, display_number, classification, asset_code, normal_side)"
            + " VALUES (?, ?, 'test', 'NGN', 'CREDIT')",
        accountId,
        "DN-" + accountId);
    return accountId;
  }

  private UUID insertJournal(UUID reverses) {
    UUID journalId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO "
            + t("ledger_journal")
            + " (journal_id, correlation_id, reverses, description, posted_at, hash)"
            + " VALUES (?, ?, ?, 'test', now(), 'h')",
        journalId,
        journalId,
        reverses);
    return journalId;
  }
}
