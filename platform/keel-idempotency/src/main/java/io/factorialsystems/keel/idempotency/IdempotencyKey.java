package io.factorialsystems.keel.idempotency;

import java.util.Objects;

/** A client-supplied idempotency key carried on every write. ADR-0004. */
public record IdempotencyKey(String value) {
  public IdempotencyKey {
    Objects.requireNonNull(value, "value");
    if (value.isBlank()) throw new IllegalArgumentException("idempotency key must not be blank");
  }
}
