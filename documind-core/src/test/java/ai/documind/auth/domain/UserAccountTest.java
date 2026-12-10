package ai.documind.auth.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserAccountTest {

  private static final Instant NOW = Instant.parse("2026-12-10T10:00:00Z");
  private static final Duration BASE = Duration.ofMinutes(15);
  private static final Duration MAX = Duration.ofHours(1);

  private final UserAccount user =
      UserAccount.register(UUID.randomUUID(), "a@example.test", "{bcrypt}x", "A", NOW);

  @Test
  void locksAfterMaxAttemptsAndDoublesEachTimeUpToTheCap() {
    fail(4);
    assertThat(user.canSignInAt(NOW)).isTrue();

    fail(1); // 5th
    assertThat(user.lockedUntil()).isEqualTo(NOW.plus(BASE));
    assertThat(user.canSignInAt(NOW.plus(BASE).minusSeconds(1))).isFalse();
    assertThat(user.canSignInAt(NOW.plus(BASE))).isTrue();

    fail(5); // 10th
    assertThat(user.lockedUntil()).isEqualTo(NOW.plus(BASE.multipliedBy(2)));
    fail(5); // 15th: 60 min = cap
    assertThat(user.lockedUntil()).isEqualTo(NOW.plus(MAX));
    fail(5); // 20th: would be 120 min, capped
    assertThat(user.lockedUntil()).isEqualTo(NOW.plus(MAX));
  }

  @Test
  void successfulLoginResetsTheCounter() {
    fail(5);
    user.recordSuccessfulLogin(NOW.plus(BASE));
    assertThat(user.failedLogins()).isZero();
    assertThat(user.lockedUntil()).isNull();
    fail(4);
    assertThat(user.canSignInAt(NOW)).isTrue();
  }

  private void fail(int times) {
    for (int i = 0; i < times; i++) {
      user.recordFailedLogin(NOW, 5, BASE, MAX);
    }
  }
}
