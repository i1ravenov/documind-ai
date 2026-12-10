package ai.documind.common.request;

import java.util.Optional;

/**
 * Where the current HTTP request came from, for audit entries. Bound with a {@link ScopedValue} by
 * the API's first filter; absent in the worker and in tests that call services directly.
 *
 * @param ip remote address as seen by the server (behind a load balancer: needs forwarded-header
 *     handling to be the client's address)
 * @param userAgent truncated to {@value #MAX_USER_AGENT} characters
 */
public record RequestOrigin(String ip, String userAgent) {

  public static final int MAX_USER_AGENT = 512;

  private static final ScopedValue<RequestOrigin> CURRENT = ScopedValue.newInstance();

  public RequestOrigin {
    if (userAgent != null && userAgent.length() > MAX_USER_AGENT) {
      userAgent = userAgent.substring(0, MAX_USER_AGENT);
    }
  }

  public static Optional<RequestOrigin> current() {
    return CURRENT.isBound() ? Optional.of(CURRENT.get()) : Optional.empty();
  }

  public <R, X extends Throwable> R call(ScopedValue.CallableOp<? extends R, X> op) throws X {
    return ScopedValue.where(CURRENT, this).call(op);
  }
}
