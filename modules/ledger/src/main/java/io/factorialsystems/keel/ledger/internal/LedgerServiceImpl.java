package io.factorialsystems.keel.ledger.internal;

import io.factorialsystems.keel.ledger.LedgerService;
import io.factorialsystems.keel.ledger.command.PlaceHold;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.ledger.command.ReverseJournal;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Package-private implementation. The posting engine, invariant enforcement, balance projection and
 * persistence are built here from task C2 onward.
 */
@Service
class LedgerServiceImpl implements LedgerService {

  @Override
  public UUID post(PostJournal command) {
    throw new UnsupportedOperationException("Ledger posting - to be implemented (C2+)");
  }

  @Override
  public UUID reverse(ReverseJournal command) {
    throw new UnsupportedOperationException("Reversal - to be implemented");
  }

  @Override
  public UUID placeHold(PlaceHold command) {
    throw new UnsupportedOperationException("Holds - to be implemented");
  }
}
