package io.factorialsystems.keel.ledger.internal;

import io.factorialsystems.keel.ledger.LedgerErrorCode;
import io.factorialsystems.keel.ledger.LedgerException;
import java.math.BigInteger;
import java.util.Map;
import java.util.UUID;

/**
 * The single availability decision (FR-2.5.3 / FR-2.5.6): available = posted - holds + floor, never
 * below zero. Code disambiguation is deterministic - {@code overdraft_not_permitted} when the
 * account has no overdraft permission and its posted balance itself would go negative; {@code
 * insufficient_available_balance} otherwise (holds or a permitted floor being breached). Flagged
 * for SME ratification (ledger-build.md §H).
 *
 * <p>Reversals never call this: force-post by design - reversal is the only correction mechanism,
 * so it must not be rejectable for insufficient funds.
 */
final class AvailabilityRule {

  private AvailabilityRule() {}

  static void check(
      UUID accountId, BigInteger postedAfter, BigInteger holdMinor, BigInteger overdraftFloor) {

    BigInteger availableAfter = postedAfter.subtract(holdMinor).add(overdraftFloor);

    if (availableAfter.signum() >= 0) {
      return;
    }

    Map<String, Object> details =
        Map.of(
            "accountId", accountId,
            "postedAfterMinor", postedAfter,
            "holdMinor", holdMinor,
            "overdraftFloorMinor", overdraftFloor,
            "shortfallMinor", availableAfter.negate());

    if (overdraftFloor.signum() == 0 && postedAfter.signum() < 0) {
      throw new LedgerException(
          LedgerErrorCode.OVERDRAFT_NOT_PERMITTED, "account has no overdraft permission", details);
    }

    throw new LedgerException(
        LedgerErrorCode.INSUFFICIENT_AVAILABLE_BALANCE, "debit exceeds available balance", details);
  }
}
