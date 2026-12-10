package ai.documind.common.error;

/**
 * The resource does not exist <em>or</em> the caller may not see it. Both cases look the same to
 * the client, so resources of other tenants cannot be discovered by probing IDs.
 */
public class NotFoundException extends DocumindException {

  /**
   * @param resource client-facing resource name, e.g. {@code "Document"}
   */
  public NotFoundException(String resource) {
    super(ErrorCode.NOT_FOUND, resource + " not found");
  }
}
