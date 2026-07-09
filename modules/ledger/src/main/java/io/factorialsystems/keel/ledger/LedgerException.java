package io.factorialsystems.keel.ledger;

import java.util.Map;

/**
 * The single exception the ledger raises for an invariant or command violation. Carries a canonical
 * {@link LedgerErrorCode} plus structured detail (account id, asset, shortfall ...) so callers and
 * the API layer branch on {@code code}, never on message prose (FR-2.11.5).
 */
public class LedgerException extends RuntimeException {

  private final LedgerErrorCode code;
  private final Map<String, Object> details;

  public LedgerException(LedgerErrorCode code, String message) {
    this(code, message, Map.of());
  }

  public LedgerException(LedgerErrorCode code, String message, Map<String, Object> details) {
    super(message);
    this.code = code;
    this.details = Map.copyOf(details);
  }

  public LedgerErrorCode code() {
    return code;
  }

  public Map<String, Object> details() {
    return details;
  }
}
