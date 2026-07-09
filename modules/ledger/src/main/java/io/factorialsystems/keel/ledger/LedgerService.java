package io.factorialsystems.keel.ledger;

import io.factorialsystems.keel.ledger.command.CaptureHold;
import io.factorialsystems.keel.ledger.command.PlaceHold;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.ledger.command.ReleaseHold;
import io.factorialsystems.keel.ledger.command.ReverseJournal;
import java.util.UUID;

/**
 * Published write API of the ledger. Every command is idempotent on its key (ADR-0004); every
 * successful write appends the event, updates the balance projection and inserts the outbox row in
 * one transaction (FR-2.3.4). Implementations live in {@code internal} and must never be referenced
 * from outside this module.
 */
public interface LedgerService {

  /** Post a balanced journal. The core write; idempotent on the command's key. */
  UUID post(PostJournal command);

  /**
   * Reverse a previously posted journal by posting a compensating journal (FR-2.7). Force-posted:
   * bypasses the availability floor - reversal is the only correction mechanism, so it must never
   * be rejectable for insufficient funds. Frozen accounts accept reversals.
   */
  UUID reverse(ReverseJournal command);

  /** Place a hold: reduces available balance without touching posted balance (FR-2.6.1). */
  UUID placeHold(PlaceHold command);

  /** Release a placed hold, restoring available balance (FR-2.6.2). */
  void releaseHold(ReleaseHold command);

  /**
   * Capture a placed hold into a posted journal (FR-2.6.3): clears the hold and posts atomically.
   * Returns the capture journal id.
   */
  UUID captureHold(CaptureHold command);
}
