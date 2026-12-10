package ai.documind.common.error;

import java.util.List;

/**
 * Input that passed syntactic validation but breaks a rule only the application can check (e.g. the
 * password policy). Rendered like Bean Validation failures: 400 {@code VALIDATION_FAILED} with the
 * {@link #violations()} as {@code errors}.
 */
public class ValidationException extends DocumindException {

  private final List<FieldViolation> violations;

  public ValidationException(List<FieldViolation> violations) {
    super(ErrorCode.VALIDATION_FAILED, "One or more fields are invalid.");
    this.violations = List.copyOf(violations);
  }

  public ValidationException(String field, String message) {
    this(List.of(new FieldViolation(field, message)));
  }

  public List<FieldViolation> violations() {
    return violations;
  }
}
