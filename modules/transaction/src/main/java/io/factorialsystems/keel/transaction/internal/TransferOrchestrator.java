package io.factorialsystems.keel.transaction.internal;

import io.factorialsystems.keel.account.AccountService;
import io.factorialsystems.keel.compliance.SanctionsScreening;
import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.rails.NipRail;
import io.factorialsystems.keel.transaction.command.Transfer;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orchestrates a transfer across the ledger, account, rails and compliance modules, reaching each
 * ONLY through its published API. The single {@code @Transactional} unit here is exactly the
 * coupling that justifies co-deploying these modules; design the steps explicitly so a future split
 * to a saga is mechanical.
 */
@Service
class TransferOrchestrator {

  private final LedgerService ledger;
  private final AccountService accounts;
  private final SanctionsScreening screening;
  private final NipRail nip;

  TransferOrchestrator(
      LedgerService ledger, AccountService accounts, SanctionsScreening screening, NipRail nip) {
    this.ledger = ledger;
    this.accounts = accounts;
    this.screening = screening;
    this.nip = nip;
  }

  @Transactional
  public UUID transfer(Transfer command) {
    // screening.check(...); accounts.assertPostingAllowed(...);
    // ledger.post(...); nip.send(...);   -- implemented from C2+
    throw new UnsupportedOperationException("Transfer orchestration - to be implemented");
  }
}
