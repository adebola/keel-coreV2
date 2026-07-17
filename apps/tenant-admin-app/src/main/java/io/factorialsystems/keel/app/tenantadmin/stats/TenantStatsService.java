package io.factorialsystems.keel.app.tenantadmin.stats;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Assembles a tenant's vital stats from control-plane sources: the open-account count from the
 * event-sourced {@code catalog.tenant_ledger_account} projection (local, fast), and the realm user
 * count from Keycloak (live, degradable). Never reads the data plane's ledger schema.
 */
@Service
public class TenantStatsService {

  private final JdbcTemplate jdbc;
  private final TenantUserCount userCount;

  TenantStatsService(JdbcTemplate jdbc, TenantUserCount userCount) {
    this.jdbc = jdbc;
    this.userCount = userCount;
  }

  public TenantStats forTenant(UUID tenantId) {
    Long open =
        jdbc.queryForObject(
            "SELECT count(*) FROM catalog.tenant_ledger_account WHERE tenant_id = ? AND NOT closed",
            Long.class,
            tenantId);
    return new TenantStats(open == null ? 0 : open, userCount.forTenant(tenantId));
  }
}
