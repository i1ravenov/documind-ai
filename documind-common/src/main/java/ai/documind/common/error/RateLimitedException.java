package ai.documind.common.error;

import java.time.Duration;

/** A rate limit or quota was hit; the client may retry after {@link #retryAfter()}. */
public class RateLimitedException extends DocumindException {

  private final Duration retryAfter;

  public RateLimitedException(String detail, Duration retryAfter) {
    super(ErrorCode.RATE_LIMITED, detail);
    if (retryAfter == null || retryAfter.isNegative()) {
      throw new IllegalArgumentException("retryAfter must be zero or positive");
    }
    this.retryAfter = retryAfter;
  }

  public Duration retryAfter() {
    return retryAfter;
  }

  /** Value for the {@code Retry-After} header: whole seconds, rounded up. */
  public long retryAfterSeconds() {
    long seconds = retryAfter.toSeconds();
    return retryAfter.toNanosPart() > 0 ? seconds + 1 : seconds;
  }
}
