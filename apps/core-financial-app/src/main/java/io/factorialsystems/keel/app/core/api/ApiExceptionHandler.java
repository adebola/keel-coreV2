package io.factorialsystems.keel.app.core.api;

import io.factorialsystems.keel.idempotency.IdempotencyConflictException;
import io.factorialsystems.keel.ledger.LedgerException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps ledger failures to RFC 7807 {@code application/problem+json} (ADR-0006) with the stable
 * machine-readable {@code code} property from ledger-build.md §E (FR-2.11.5) - callers branch on
 * {@code code}, never on prose. Bean-validation and missing-header failures are rendered as
 * problem+json by Spring (spring.mvc.problemdetails.enabled).
 */
@RestControllerAdvice
class ApiExceptionHandler {

  @ExceptionHandler(LedgerException.class)
  ProblemDetail ledger(LedgerException e) {
    HttpStatus status =
        switch (e.code().category()) {
          case VALIDATION -> HttpStatus.UNPROCESSABLE_ENTITY;
          case NOT_FOUND -> HttpStatus.NOT_FOUND;
          case CONFLICT -> HttpStatus.CONFLICT;
        };

    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
    problem.setProperty("code", e.code().wire());
    e.details().forEach((k, v) -> problem.setProperty(k, String.valueOf(v)));

    return problem;
  }

  @ExceptionHandler(IdempotencyConflictException.class)
  ProblemDetail idempotencyConflict(IdempotencyConflictException e) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    problem.setProperty("code", "idempotency_conflict");
    return problem;
  }
}
