package ai.documind.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class ErrorCodeTest {

  @Test
  void typeIsAStableUrnDerivedFromTheName() {
    assertThat(ErrorCode.VALIDATION_FAILED.type())
        .isEqualTo("urn:documind:problem:validation-failed");
  }

  @Test
  void forStatusPicksTheGenericCode() {
    assertThat(ErrorCode.forStatus(400)).isEqualTo(ErrorCode.MALFORMED_REQUEST);
    assertThat(ErrorCode.forStatus(404)).isEqualTo(ErrorCode.NOT_FOUND);
    assertThat(ErrorCode.forStatus(418)).isEqualTo(ErrorCode.MALFORMED_REQUEST);
    assertThat(ErrorCode.forStatus(502)).isEqualTo(ErrorCode.INTERNAL_ERROR);
  }

  @Test
  void retryAfterIsRoundedUpToWholeSeconds() {
    assertThat(new RateLimitedException("x", Duration.ofMillis(1500)).retryAfterSeconds())
        .isEqualTo(2);
    assertThat(new RateLimitedException("x", Duration.ofSeconds(3)).retryAfterSeconds())
        .isEqualTo(3);
  }
}
