package io.factorialsystems.keel.ledger;

import io.factorialsystems.keel.ledger.command.CloseAccount;
import io.factorialsystems.keel.ledger.command.FreezeAccount;
import io.factorialsystems.keel.ledger.command.OpenAccount;
import io.factorialsystems.keel.ledger.command.UnfreezeAccount;
import io.factorialsystems.keel.money.Asset;
import java.util.Optional;
import java.util.UUID;

/**
 * Published account lifecycle API (FR-2.1): open fixes asset + normal side forever; FROZEN is
 * reversible; CLOSED is terminal and requires a zero balance. Every command is idempotent on its
 * key (ADR-0004). Implementations live in {@code internal}.
 */
public interface LedgerAccountService {

  /** Open an account fixed to one asset and one normal balance side. Returns the account id. */
  UUID open(OpenAccount command);

  /** OPEN -> FROZEN. A frozen account rejects new postings except authorised reversals. */
  void freeze(FreezeAccount command);

  /** FROZEN -> OPEN. */
  void unfreeze(UnfreezeAccount command);

  /** {OPEN, FROZEN} -> CLOSED. Rejected with non_zero_balance_on_close unless balance is zero. */
  void close(CloseAccount command);

  /** Account metadata by opaque id. */
  Optional<LedgerAccount> find(UUID accountId);

  /** Look up an asset in the tenant's governed registry (FR-2.10.5). */
  Optional<Asset> findAsset(String code);
}
