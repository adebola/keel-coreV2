package io.factorialsystems.keel.money;

/** Thrown when arithmetic is attempted across two different assets. */
public class MismatchedAssetException extends RuntimeException {
  public MismatchedAssetException(Asset expected, Asset actual) {
    super("Cannot operate across assets: " + expected.code() + " vs " + actual.code());
  }
}
