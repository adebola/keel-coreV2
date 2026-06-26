package io.factorialsystems.keel.money;

import java.util.Objects;

/** A unit of value: a code, a class, and a minor-unit scale (decimal places). */
public record Asset(String code, AssetClass assetClass, int scale) {

  public Asset {
    Objects.requireNonNull(code, "code");
    Objects.requireNonNull(assetClass, "assetClass");
    if (scale < 0) throw new IllegalArgumentException("scale must be >= 0");
  }

  public static final Asset NGN = new Asset("NGN", AssetClass.FIAT, 2);
  public static final Asset E_NGN = new Asset("eNGN", AssetClass.CBDC, 2);
  public static final Asset C_NGN = new Asset("cNGN", AssetClass.STABLECOIN, 2);
}
