package io.factorialsystems.keel.money;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class MoneyTest {

  @Test
  void adds_amounts_of_the_same_asset() {
    var a = Money.ofMinor(1_000_00, Asset.NGN);
    var b = Money.ofMinor(2_500_00, Asset.NGN);
    assertEquals(Money.ofMinor(3_500_00, Asset.NGN), a.plus(b));
  }

  @Test
  void rejects_arithmetic_across_assets() {
    var ngn = Money.ofMinor(100, Asset.NGN);
    var cngn = Money.ofMinor(100, Asset.C_NGN);
    assertThrows(MismatchedAssetException.class, () -> ngn.plus(cngn));
  }
}
