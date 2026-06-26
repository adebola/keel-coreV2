package io.factorialsystems.keel.money;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Immutable, asset-tagged monetary amount stored as an integer count of minor units (e.g. kobo for
 * NGN). No floating point is ever used; arithmetic across different assets is rejected at runtime.
 * ADR-0002.
 */
public final class Money {

  private final BigInteger minorUnits;
  private final Asset asset;

  private Money(BigInteger minorUnits, Asset asset) {
    this.minorUnits = Objects.requireNonNull(minorUnits, "minorUnits");
    this.asset = Objects.requireNonNull(asset, "asset");
  }

  public static Money ofMinor(long minorUnits, Asset asset) {
    return new Money(BigInteger.valueOf(minorUnits), asset);
  }

  public static Money ofMinor(BigInteger minorUnits, Asset asset) {
    return new Money(minorUnits, asset);
  }

  public static Money zero(Asset asset) {
    return new Money(BigInteger.ZERO, asset);
  }

  public Money plus(Money other) {
    requireSameAsset(other);
    return new Money(minorUnits.add(other.minorUnits), asset);
  }

  public Money minus(Money other) {
    requireSameAsset(other);
    return new Money(minorUnits.subtract(other.minorUnits), asset);
  }

  public Money negate() {
    return new Money(minorUnits.negate(), asset);
  }

  public int compareTo(Money other) {
    requireSameAsset(other);
    return minorUnits.compareTo(other.minorUnits);
  }

  public boolean isNegative() {
    return minorUnits.signum() < 0;
  }

  public boolean isZero() {
    return minorUnits.signum() == 0;
  }

  public BigInteger minorUnits() {
    return minorUnits;
  }

  public Asset asset() {
    return asset;
  }

  private void requireSameAsset(Money other) {
    if (!asset.equals(other.asset)) {
      throw new MismatchedAssetException(asset, other.asset);
    }
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof Money m)) return false;
    return minorUnits.equals(m.minorUnits) && asset.equals(m.asset);
  }

  @Override
  public int hashCode() {
    return Objects.hash(minorUnits, asset);
  }

  @Override
  public String toString() {
    return asset.code() + " " + minorUnits + " (minor)";
  }
}
