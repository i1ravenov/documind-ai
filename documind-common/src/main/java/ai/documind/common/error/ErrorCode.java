package ai.documind.common.error;

import java.util.Locale;

/**
 * Stable, machine-readable error codes returned as {@code errorCode} in RFC 9457 problem responses
 * (docs/api/openapi.yaml). Clients may switch on them; never rename a published code.
 *
 * <p>Domain-specific codes (e.g. {@code DOCUMENT_TOO_LARGE}) are added here by the milestone that
 * introduces them.
 */
public enum ErrorCode {
  // Order matters for forStatus(): the first code with a given status is its generic fallback.
  MALFORMED_REQUEST(400, "Malformed request"),
  VALIDATION_FAILED(400, "Validation failed"),
  UNAUTHENTICATED(401, "Authentication required"),
  ACCESS_DENIED(403, "Access denied"),
  NOT_FOUND(404, "Resource not found"),
  METHOD_NOT_ALLOWED(405, "Method not allowed"),
  NOT_ACCEPTABLE(406, "Not acceptable"),
  CONFLICT(409, "Conflict"),
  GONE(410, "No longer available"),
  PAYLOAD_TOO_LARGE(413, "Payload too large"),
  UNSUPPORTED_MEDIA_TYPE(415, "Unsupported media type"),
  UNPROCESSABLE(422, "Request cannot be processed"),
  RATE_LIMITED(429, "Too many requests"),
  INTERNAL_ERROR(500, "Internal server error"),
  SERVICE_UNAVAILABLE(503, "Service temporarily unavailable");

  private static final String TYPE_PREFIX = "urn:documind:problem:";

  private final int status;
  private final String title;

  ErrorCode(int status, String title) {
    this.status = status;
    this.title = title;
  }

  /** HTTP status this code is returned with. */
  public int status() {
    return status;
  }

  /** Short, human-readable summary; the same for every occurrence of the code. */
  public String title() {
    return title;
  }

  /** Problem {@code type} URI, e.g. {@code urn:documind:problem:validation-failed}. */
  public String type() {
    return TYPE_PREFIX + name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  /** Generic code for a status that has no specific code (e.g. errors raised by the framework). */
  public static ErrorCode forStatus(int status) {
    for (ErrorCode code : values()) {
      if (code.status == status) {
        return code;
      }
    }
    return status >= 500 ? INTERNAL_ERROR : MALFORMED_REQUEST;
  }
}
