package ai.documind.common.error;

/** One invalid field or parameter, returned in the {@code errors} array of a problem response. */
public record FieldViolation(String field, String message) {}
