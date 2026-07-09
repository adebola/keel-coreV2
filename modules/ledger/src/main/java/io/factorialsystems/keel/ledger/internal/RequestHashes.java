package io.factorialsystems.keel.ledger.internal;

import io.factorialsystems.keel.ledger.PostingLine;
import io.factorialsystems.keel.ledger.command.CaptureHold;
import io.factorialsystems.keel.ledger.command.CloseAccount;
import io.factorialsystems.keel.ledger.command.FreezeAccount;
import io.factorialsystems.keel.ledger.command.OpenAccount;
import io.factorialsystems.keel.ledger.command.PlaceHold;
import io.factorialsystems.keel.ledger.command.PostJournal;
import io.factorialsystems.keel.ledger.command.ReleaseHold;
import io.factorialsystems.keel.ledger.command.ReverseJournal;
import io.factorialsystems.keel.ledger.command.UnfreezeAccount;
import java.math.BigInteger;
import java.util.stream.Collectors;

/**
 * Deterministic request hashes for idempotency (ADR-0004). Hand-built canonical strings with fixed
 * field order - never a default ObjectMapper serialisation, whose key order is not contractual. Two
 * requests are "the same" iff their canonical strings match; a reused key with a different hash is
 * an idempotency_conflict.
 */
final class RequestHashes {

  private RequestHashes() {}

  static String of(OpenAccount c) {
    return Hashing.sha256Hex(
        "open-account|"
            + c.displayNumber()
            + "|"
            + c.classification()
            + "|"
            + c.assetCode()
            + "|"
            + c.normalSide()
            + "|"
            + (c.overdraftFloorMinor() == null ? BigInteger.ZERO : c.overdraftFloorMinor()));
  }

  static String of(FreezeAccount c) {
    return Hashing.sha256Hex("freeze-account|" + c.accountId() + "|" + c.reason());
  }

  static String of(UnfreezeAccount c) {
    return Hashing.sha256Hex("unfreeze-account|" + c.accountId() + "|" + c.reason());
  }

  static String of(CloseAccount c) {
    return Hashing.sha256Hex("close-account|" + c.accountId() + "|" + c.reason());
  }

  static String of(PostJournal c) {
    String legs =
        c.postings() == null
            ? ""
            : c.postings().stream().map(RequestHashes::leg).collect(Collectors.joining(";"));
    return Hashing.sha256Hex(
        "post-journal|" + c.description() + "|" + c.correlationId() + "|" + legs);
  }

  static String of(ReverseJournal c) {
    return Hashing.sha256Hex("reverse-journal|" + c.journalId() + "|" + c.reason());
  }

  static String of(PlaceHold c) {
    return Hashing.sha256Hex(
        "place-hold|"
            + c.accountId()
            + "|"
            + (c.amount() == null ? "" : c.amount().minorUnits() + "|" + c.amount().asset().code())
            + "|"
            + c.reason()
            + "|"
            + c.correlationId());
  }

  static String of(ReleaseHold c) {
    return Hashing.sha256Hex("release-hold|" + c.holdId() + "|" + c.reason());
  }

  static String of(CaptureHold c) {
    return Hashing.sha256Hex(
        "capture-hold|" + c.holdId() + "|" + c.counterpartyAccountId() + "|" + c.description());
  }

  private static String leg(PostingLine leg) {
    return leg.accountId()
        + ","
        + leg.direction()
        + ","
        + (leg.amount() == null
            ? ""
            : leg.amount().minorUnits() + "," + leg.amount().asset().code());
  }
}
