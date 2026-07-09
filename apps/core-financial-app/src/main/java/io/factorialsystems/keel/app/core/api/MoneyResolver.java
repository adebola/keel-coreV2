package io.factorialsystems.keel.app.core.api;

import io.factorialsystems.keel.ledger.LedgerAccountService;
import io.factorialsystems.keel.ledger.LedgerErrorCode;
import io.factorialsystems.keel.ledger.LedgerException;
import io.factorialsystems.keel.money.Asset;
import io.factorialsystems.keel.money.Money;
import java.math.BigInteger;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Builds Money from wire amounts by resolving the asset against the tenant's governed registry - an
 * unknown code never becomes a fabricated Asset.
 */
@Component
class MoneyResolver {

  private final LedgerAccountService accounts;

  MoneyResolver(LedgerAccountService accounts) {
    this.accounts = accounts;
  }

  Money resolve(BigInteger amountMinor, String assetCode) {
    Asset asset =
        accounts
            .findAsset(assetCode)
            .orElseThrow(
                () ->
                    new LedgerException(
                        LedgerErrorCode.MISMATCHED_ASSET,
                        "unknown asset code: not in this tenant's registry",
                        Map.of("assetCode", String.valueOf(assetCode))));
    return Money.ofMinor(amountMinor, asset);
  }
}
