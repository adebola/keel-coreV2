package io.factorialsystems.keel.app.tenantadmin.api;

import io.factorialsystems.keel.app.tenantadmin.security.MfaRequiredException;
import io.factorialsystems.keel.idempotency.IdempotencyConflictException;
import io.factorialsystems.keel.tenant.exceptions.IllegalTenantTransitionException;
import io.factorialsystems.keel.tenant.exceptions.TenantNotFoundException;
import io.factorialsystems.keel.tenant.exceptions.TenantProvisioningException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps domain and authorization failures to RFC 7807 {@code application/problem+json} (ADR-0006).
 * Bean-validation and missing-header failures are already rendered as problem+json by Spring Boot
 * (spring.mvc.problemdetails.enabled).
 */
@RestControllerAdvice
class ApiExceptionHandler {

  @ExceptionHandler(TenantNotFoundException.class)
  ProblemDetail notFound(TenantNotFoundException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
  }

  @ExceptionHandler(IllegalTenantTransitionException.class)
  ProblemDetail conflict(IllegalTenantTransitionException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
  }

  @ExceptionHandler(IdempotencyConflictException.class)
  ProblemDetail idempotencyConflict(IdempotencyConflictException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
  }

  @ExceptionHandler(MfaRequiredException.class)
  ProblemDetail mfaRequired(MfaRequiredException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.getMessage());
  }

  @ExceptionHandler(TenantProvisioningException.class)
  ProblemDetail provisioningFailed(TenantProvisioningException e) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, e.getMessage());
  }
}
