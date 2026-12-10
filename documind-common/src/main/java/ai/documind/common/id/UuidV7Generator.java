package ai.documind.common.id;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Generates time-ordered UUID version 7 identifiers (RFC 9562 §5.7) for primary keys: new rows land
 * at the end of B-tree indexes instead of random pages (docs/architecture/database-schema.md §1).
 *
 * <p>Layout: 48-bit Unix milliseconds, version 7, 12-bit sequence ({@code rand_a}), variant, 62
 * random bits ({@code rand_b}). The 12 bits are a counter seeded randomly each millisecond (RFC
 * 9562 §6.2, method 1), so IDs from one generator are strictly increasing, even when many are
 * created in the same millisecond or the clock steps back.
 *
 * <p>Thread-safe. JDK 25 has no UUIDv7 factory, and PostgreSQL 17 has no {@code uuidv7()}.
 */
public final class UuidV7Generator {

  private static final int MAX_SEQUENCE = 0xFFF;

  private final Clock clock;
  private final RandomGenerator random;

  private long lastMillis = -1;
  private int sequence;

  public UuidV7Generator() {
    this(Clock.systemUTC(), new SecureRandom());
  }

  public UuidV7Generator(Clock clock, RandomGenerator random) {
    this.clock = clock;
    this.random = random;
  }

  public UUID next() {
    long millis;
    int seq;
    synchronized (this) {
      long now = clock.millis();
      if (now > lastMillis) {
        lastMillis = now;
        // Start in the lower half so the counter rarely overflows within one millisecond.
        sequence = random.nextInt(MAX_SEQUENCE / 2);
      } else if (++sequence > MAX_SEQUENCE) {
        // Same millisecond exhausted, or the clock went back: borrow the next millisecond.
        lastMillis++;
        sequence = 0;
      }
      millis = lastMillis;
      seq = sequence;
    }
    long msb = (millis << 16) | (0x7L << 12) | seq;
    long lsb = (random.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
    return new UUID(msb, lsb);
  }

  /** The Unix millisecond timestamp embedded in a version 7 UUID. */
  public static long timestampMillis(UUID uuid) {
    if (uuid.version() != 7) {
      throw new IllegalArgumentException("Not a version 7 UUID: " + uuid);
    }
    return uuid.getMostSignificantBits() >>> 16;
  }
}
