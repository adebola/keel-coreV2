package io.factorialsystems.keel.app.core.recon;

import io.factorialsystems.keel.app.core.tenancy.TenantSchemaIterator;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Daily full rebuild (FR-2.9.2, I-3): per tenant, folds every account's postings and asserts
 * equality with the materialised balance rows (posted AND held), plus the per-account gap check
 * {@code COUNT(*) == MAX(sequence)} (I-7). Any variance row is a Sev-1 by definition - logged with
 * the stable {@code LEDGER_RECON_VARIANCE} marker that the Grafana alert rule matches. (Add a
 * Micrometer counter when the data plane gains a metrics registry.) Read-only plumbing SQL
 * (ADR-0012).
 */
@Component
@Profile("recon")
public class DailyRebuildJob {

  private static final Logger log = LoggerFactory.getLogger(DailyRebuildJob.class);
  static final String VARIANCE_MARKER = "LEDGER_RECON_VARIANCE";

  private static final String VARIANCE_SQL =
      """
      SELECT b.account_id, b.posted_minor, COALESCE(f.folded, 0) AS folded,
             b.hold_minor, COALESCE(h.placed, 0) AS held
      FROM ledger_balance b
      LEFT JOIN (SELECT p.account_id,
                        SUM(CASE WHEN p.direction = a.normal_side THEN p.amount_minor
                                 ELSE -p.amount_minor END) AS folded
                 FROM ledger_posting p JOIN ledger_account a ON a.account_id = p.account_id
                 GROUP BY p.account_id) f ON f.account_id = b.account_id
      LEFT JOIN (SELECT account_id, SUM(amount_minor) AS placed FROM ledger_hold
                 WHERE state = 'PLACED' GROUP BY account_id) h ON h.account_id = b.account_id
      WHERE b.posted_minor <> COALESCE(f.folded, 0) OR b.hold_minor <> COALESCE(h.placed, 0)
      """;

  private static final String GAP_SQL =
      """
      SELECT account_id, COUNT(*) AS cnt, MAX(sequence) AS max_seq
      FROM ledger_posting GROUP BY account_id HAVING COUNT(*) <> MAX(sequence)
      """;

  private final TenantSchemaIterator tenants;
  private final JdbcTemplate routedJdbc;

  DailyRebuildJob(TenantSchemaIterator tenants, JdbcTemplate routedJdbc) {
    this.tenants = tenants;
    this.routedJdbc = routedJdbc;
  }

  @Scheduled(cron = "${keel.ledger.recon.rebuild-cron:0 15 2 * * *}")
  public void rebuildAllTenants() {
    tenants.forEachActiveTenant((tenantId, schema) -> rebuildOne(tenantId));
  }

  /** Returns the number of variance findings for the pinned tenant (0 = provably consistent). */
  public int rebuildOne(String tenantId) {
    int findings = 0;
    List<Map<String, Object>> variances = routedJdbc.queryForList(VARIANCE_SQL);
    for (Map<String, Object> v : variances) {
      findings++;
      log.error(
          "{} tenant={} account={} posted={} folded={} held={} placedHolds={}",
          VARIANCE_MARKER,
          tenantId,
          v.get("account_id"),
          v.get("posted_minor"),
          v.get("folded"),
          v.get("hold_minor"),
          v.get("held"));
    }
    List<Map<String, Object>> gaps = routedJdbc.queryForList(GAP_SQL);
    for (Map<String, Object> g : gaps) {
      findings++;
      log.error(
          "{} tenant={} account={} sequence gap: count={} maxSeq={}",
          VARIANCE_MARKER,
          tenantId,
          g.get("account_id"),
          g.get("cnt"),
          g.get("max_seq"));
    }
    if (findings == 0) {
      log.info(
          "ledger rebuild clean for tenant {}: balance == fold(postings) everywhere", tenantId);
    }
    return findings;
  }
}
