package ai.documind.common.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

class UuidV7GeneratorTest {

  private static final Instant NOW = Instant.parse("2026-12-10T12:00:00.123Z");

  @Test
  void producesVersion7WithRfcVariantAndEmbeddedTimestamp() {
    var generator = new UuidV7Generator(Clock.fixed(NOW, ZoneOffset.UTC), new Random(1));
    UUID id = generator.next();

    assertThat(id.version()).isEqualTo(7);
    assertThat(id.variant()).isEqualTo(2);
    assertThat(UuidV7Generator.timestampMillis(id)).isEqualTo(NOW.toEpochMilli());
  }

  @Test
  void isStrictlyIncreasingWithinOneMillisecondAndAcrossCounterOverflow() {
    // A fixed clock forces every ID into the same millisecond: 10,000 > 4,096 counter values.
    var generator = new UuidV7Generator(Clock.fixed(NOW, ZoneOffset.UTC), new Random(2));
    List<UUID> ids = new ArrayList<>();
    for (int i = 0; i < 10_000; i++) {
      ids.add(generator.next());
    }
    assertThat(ids).isSorted().doesNotHaveDuplicates();
    assertThat(UuidV7Generator.timestampMillis(ids.getLast())).isGreaterThan(NOW.toEpochMilli());
  }

  @Test
  void staysMonotonicWhenTheClockGoesBackwards() {
    var clock = new MutableClock(NOW);
    var generator = new UuidV7Generator(clock, new Random(3));
    UUID before = generator.next();
    clock.now = NOW.minusSeconds(5);
    assertThat(generator.next()).isGreaterThan(before);
  }

  @Test
  void textualOrderMatchesCreationOrderAcrossMilliseconds() {
    var clock = new MutableClock(NOW);
    var generator = new UuidV7Generator(clock, new Random(4));
    UUID first = generator.next();
    clock.now = NOW.plusMillis(1);
    UUID second = generator.next();
    // PostgreSQL compares uuid bytewise, i.e. like the hex string.
    assertThat(first.toString()).isLessThan(second.toString());
  }

  @Test
  void isUniqueUnderConcurrency() throws Exception {
    var generator = new UuidV7Generator();
    var ids = ConcurrentHashMap.<UUID>newKeySet();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int t = 0; t < 16; t++) {
        executor.submit(
            () -> {
              for (int i = 0; i < 2_000; i++) {
                ids.add(generator.next());
              }
            });
      }
    }
    assertThat(ids).hasSize(32_000);
  }

  @Test
  void rejectsNonVersion7InTimestampExtraction() {
    assertThatThrownBy(() -> UuidV7Generator.timestampMillis(UUID.randomUUID()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static final class MutableClock extends Clock {
    Instant now;

    MutableClock(Instant now) {
      this.now = now;
    }

    @Override
    public java.time.ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
