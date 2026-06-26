package io.factorialsystems.keel.ledger;

import io.factorialsystems.keel.ledger.command.PlaceHold;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.ledger.command.ReverseJournal;
import java.util.UUID;

/**
 * Published API of the ledger. Implementations live in {@code internal} and must never be
 * referenced from outside this module.
 */
public interface LedgerService {

  /** Post a balanced journal. The core write; idempotent on the command's key. */
  UUID post(PostJournal command);

  /** Reverse a previously posted journal by posting a compensating journal. */
  UUID reverse(ReverseJournal command);

  /** Place a hold against an account's available balance. */
  UUID placeHold(PlaceHold command);
}
