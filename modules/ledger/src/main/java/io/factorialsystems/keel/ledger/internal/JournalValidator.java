package io.factorialsystems.keel.ledger.internal;

import io.factorialsystems.keel.ledger.Direction;
import io.factorialsystems.keel.ledger.LedgerErrorCode;
import io.factorialsystems.keel.ledger.LedgerException;
import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.money.Asset;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure, side-effect-free journal shape validation (FR-2.2.1-2.2.5): >= 2 legs, non-negative
 * amounts, directions present, exactly one asset, debits == credits. Runs before any lock or write,
 * so the posting engine only ever sees a well-formed journal. Once {@link #validate} passes,
 * cross-asset Money arithmetic downstream is impossible by construction.
 */
final class JournalValidator {

  private JournalValidator() {}

  /** Validates the journal shape and returns its single asset. */
  static Asset validate(List<PostingLine> postings) {
    Objects.requireNonNull(postings, "postings");

    if (postings.size() < 2) {
      throw new LedgerException(
          LedgerErrorCode.JOURNAL_UNBALANCED,
          "a journal needs at least two postings",
          Map.of("legs", postings.size()));
    }

    Asset asset = null;
    BigInteger debits = BigInteger.ZERO;
    BigInteger credits = BigInteger.ZERO;

    for (PostingLine leg : postings) {
      Objects.requireNonNull(leg.accountId(), "accountId");
      Objects.requireNonNull(leg.amount(), "amount");

      if (leg.direction() == null) {
        throw new LedgerException(
            LedgerErrorCode.INVALID_POSTING_DIRECTION,
            "posting direction must be DEBIT or CREDIT",
            Map.of("accountId", leg.accountId()));
      }

      if (leg.amount().isNegative()) {
        throw new LedgerException(
            LedgerErrorCode.NEGATIVE_AMOUNT,
            "posting amounts are unsigned; direction carries the sign",
            Map.of("accountId", leg.accountId(), "amountMinor", leg.amount().minorUnits()));
      }

      Asset legAsset = leg.amount().asset();
      if (asset == null) {
        asset = legAsset;
      } else if (!asset.equals(legAsset)) {
        throw new LedgerException(
            LedgerErrorCode.CROSS_ASSET_JOURNAL,
            "a journal balances within exactly one asset; model conversions as two linked journals",
            Map.of("assets", asset.code() + "," + legAsset.code()));
      }

      if (leg.direction() == Direction.DEBIT) {
        debits = debits.add(leg.amount().minorUnits());
      } else {
        credits = credits.add(leg.amount().minorUnits());
      }
    }

    if (debits.compareTo(credits) != 0) {
      throw new LedgerException(
          LedgerErrorCode.JOURNAL_UNBALANCED,
          "total debits must equal total credits",
          Map.of("debitsMinor", debits, "creditsMinor", credits, "assetCode", asset.code()));
    }

    return asset;
  }

  /**
   * A posting's signed effect on its account's balance (FR-2.2.4): increase when the direction
   * matches the account's normal side, decrease otherwise.
   */
  static BigInteger signedDelta(Direction direction, Direction normalSide, BigInteger amountMinor) {
    return direction == normalSide ? amountMinor : amountMinor.negate();
  }
}
