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
 * Continuous cheap tripwire (FR-2.9.3): each account's latest posting {@code balance_after} must
 * equal the materialised {@code posted_minor} - an independent per-line witness, checkable without
 * folding history. Runs every minute so drift is detected within 60s; any hit is the same Sev-1
 * marker the rebuild uses.
 */
@Component
@Profile("recon")
public class TripwireJob {

  private static final Logger log = LoggerFactory.getLogger(TripwireJob.class);

  private static final String TRIPWIRE_SQL =
      """
      SELECT b.account_id, b.posted_minor, lp.balance_after
      FROM ledger_balance b
      JOIN LATERAL (SELECT balance_after FROM ledger_posting p
                    WHERE p.account_id = b.account_id
                    ORDER BY sequence DESC LIMIT 1) lp ON TRUE
      WHERE lp.balance_after <> b.posted_minor
      """;

  private final TenantSchemaIterator tenants;
  private final JdbcTemplate routedJdbc;

  TripwireJob(TenantSchemaIterator tenants, JdbcTemplate routedJdbc) {
    this.tenants = tenants;
    this.routedJdbc = routedJdbc;
  }

  @Scheduled(fixedDelayString = "${keel.ledger.recon.tripwire-ms:60000}")
  public void checkAllTenants() {
    tenants.forEachActiveTenant((tenantId, schema) -> checkOne(tenantId));
  }

  /** Returns the number of drifted accounts for the pinned tenant. */
  public int checkOne(String tenantId) {
    List<Map<String, Object>> drifted = routedJdbc.queryForList(TRIPWIRE_SQL);
    for (Map<String, Object> d : drifted) {
      log.error(
          "{} tenant={} account={} tripwire: latest balance_after={} but posted_minor={}",
          DailyRebuildJob.VARIANCE_MARKER,
          tenantId,
          d.get("account_id"),
          d.get("balance_after"),
          d.get("posted_minor"));
    }
    return drifted.size();
  }
}
