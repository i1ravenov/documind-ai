package ai.documind.api.error;

import ai.documind.common.error.DocumindException;
import ai.documind.common.error.ErrorCode;
import ai.documind.common.error.FieldViolation;
import ai.documind.common.error.RateLimitedException;
import ai.documind.common.error.ValidationException;
import ai.documind.core.logging.LoggingContext;
import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Turns every exception into an RFC 9457 {@code application/problem+json} response with {@code
 * errorCode} and {@code traceId} (docs/api/openapi.yaml, {@code Problem}). Spring MVC's own
 * exceptions are handled by the base class; everything passes through {@link
 * #handleExceptionInternal} so the shape is always the same.
 *
 * <p>Responses never contain exception messages from unexpected errors or stack traces; those are
 * logged with the trace ID instead. Security filter errors are routed here too ({@link
 * ProblemSecurityHandlers}).
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
  private static final String ERROR_CODE = "errorCode";

  @ExceptionHandler(DocumindException.class)
  ResponseEntity<Object> handleDocumind(DocumindException ex, WebRequest request) {
    var headers = new HttpHeaders();
    if (ex instanceof RateLimitedException rateLimited) {
      headers.set(HttpHeaders.RETRY_AFTER, Long.toString(rateLimited.retryAfterSeconds()));
    }
    List<FieldViolation> errors =
        ex instanceof ValidationException invalid ? invalid.violations() : null;
    return problem(ex, ex.errorCode(), ex.getMessage(), errors, headers, request);
  }

  @ExceptionHandler(AuthenticationException.class)
  ResponseEntity<Object> handleAuthentication(AuthenticationException ex, WebRequest request) {
    var headers = new HttpHeaders();
    headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
    return problem(
        ex,
        ErrorCode.UNAUTHENTICATED,
        "Authentication is required to access this resource.",
        null,
        headers,
        request);
  }

  @ExceptionHandler(AccessDeniedException.class)
  ResponseEntity<Object> handleAccessDenied(AccessDeniedException ex, WebRequest request) {
    return problem(
        ex,
        ErrorCode.ACCESS_DENIED,
        "You do not have permission to perform this action.",
        null,
        new HttpHeaders(),
        request);
  }

  /** Bean Validation on service methods ({@code @Validated} beans). */
  @ExceptionHandler(ConstraintViolationException.class)
  ResponseEntity<Object> handleConstraintViolation(
      ConstraintViolationException ex, WebRequest request) {
    List<FieldViolation> errors =
        ex.getConstraintViolations().stream()
            .map(v -> new FieldViolation(v.getPropertyPath().toString(), v.getMessage()))
            .toList();
    return problem(
        ex,
        ErrorCode.VALIDATION_FAILED,
        "One or more values are invalid.",
        errors,
        new HttpHeaders(),
        request);
  }

  @ExceptionHandler({DuplicateKeyException.class, OptimisticLockingFailureException.class})
  ResponseEntity<Object> handleConflict(Exception ex, WebRequest request) {
    return problem(
        ex,
        ErrorCode.CONFLICT,
        "The resource already exists or was changed concurrently. Reload and try again.",
        null,
        new HttpHeaders(),
        request);
  }

  /** Last resort: never echo the exception message, it may contain SQL, paths or other data. */
  @ExceptionHandler(Exception.class)
  ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
    return problem(
        ex,
        ErrorCode.INTERNAL_ERROR,
        "An unexpected error occurred. Quote the traceId when reporting it.",
        null,
        new HttpHeaders(),
        request);
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldViolation> errors = new ArrayList<>();
    for (var error : ex.getBindingResult().getAllErrors()) {
      String field = error instanceof FieldError f ? f.getField() : error.getObjectName();
      errors.add(new FieldViolation(field, error.getDefaultMessage()));
    }
    return problem(
        ex,
        ErrorCode.VALIDATION_FAILED,
        "One or more fields are invalid.",
        errors,
        headers,
        request);
  }

  @Override
  protected ResponseEntity<Object> handleHandlerMethodValidationException(
      HandlerMethodValidationException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldViolation> errors = new ArrayList<>();
    for (var result : ex.getParameterValidationResults()) {
      String parameter = result.getMethodParameter().getParameterName();
      for (MessageSourceResolvable error : result.getResolvableErrors()) {
        errors.add(new FieldViolation(parameter, error.getDefaultMessage()));
      }
    }
    return problem(
        ex,
        ErrorCode.VALIDATION_FAILED,
        "One or more parameters are invalid.",
        errors,
        headers,
        request);
  }

  /** Single exit point: every problem gets type, title, errorCode and traceId here. */
  @Override
  protected @Nullable ResponseEntity<Object> handleExceptionInternal(
      Exception ex,
      @Nullable Object body,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    ProblemDetail problem = body instanceof ProblemDetail pd ? pd : ProblemDetail.forStatus(status);
    Map<String, Object> properties = problem.getProperties();
    ErrorCode code =
        properties != null && properties.get(ERROR_CODE) instanceof String name
            ? ErrorCode.valueOf(name)
            : ErrorCode.forStatus(status.value());
    if (ex instanceof NoResourceFoundException) {
      problem.setDetail("No resource exists at this path."); // default text names static resources
    } else if (problem.getDetail() == null) {
      problem.setDetail(code.title() + "."); // some framework errors carry none
    }
    problem.setType(URI.create(code.type()));
    problem.setTitle(code.title());
    problem.setProperty(ERROR_CODE, code.name());
    problem.setProperty("traceId", LoggingContext.traceId());
    logException(ex, status, code);
    return super.handleExceptionInternal(ex, problem, headers, status, request);
  }

  private ResponseEntity<Object> problem(
      Exception ex,
      ErrorCode code,
      String detail,
      @Nullable List<FieldViolation> errors,
      HttpHeaders headers,
      WebRequest request) {
    HttpStatusCode status = HttpStatusCode.valueOf(code.status());
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setProperty(ERROR_CODE, code.name());
    if (errors != null) {
      problem.setProperty("errors", errors);
    }
    return handleExceptionInternal(ex, problem, headers, status, request);
  }

  private static void logException(Exception ex, HttpStatusCode status, ErrorCode code) {
    if (status.is5xxServerError()) {
      log.error("Request failed with {} {}", status.value(), code, ex);
    } else if (log.isDebugEnabled()) {
      log.debug("Request rejected with {} {}: {}", status.value(), code, ex.toString());
    }
  }
}
