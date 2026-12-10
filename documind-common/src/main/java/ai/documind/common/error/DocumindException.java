package ai.documind.common.error;

/**
 * An expected failure of a business operation, mapped by the API to a problem response with the
 * given {@link ErrorCode}.
 *
 * <p>The message is the {@code detail} shown to the client: it must be safe to disclose (no SQL,
 * internal identifiers of other tenants, file paths, or exception text). Put internal information
 * in the {@code cause}, which is only logged.
 */
public class DocumindException extends RuntimeException {

  private final ErrorCode errorCode;

  public DocumindException(ErrorCode errorCode, String detail) {
    super(detail);
    this.errorCode = errorCode;
  }

  public DocumindException(ErrorCode errorCode, String detail, Throwable cause) {
    super(detail, cause);
    this.errorCode = errorCode;
  }

  public ErrorCode errorCode() {
    return errorCode;
  }
}
