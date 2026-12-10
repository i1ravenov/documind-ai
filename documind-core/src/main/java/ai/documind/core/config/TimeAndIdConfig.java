package ai.documind.core.config;

import ai.documind.common.id.UuidV7Generator;
import java.security.SecureRandom;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Time and identifiers are injected, never read statically ({@code Instant.now()}, {@code
 * UUID.randomUUID()}), so tests can pin them.
 */
@Configuration(proxyBeanMethods = false)
class TimeAndIdConfig {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  UuidV7Generator uuidV7Generator(Clock clock) {
    return new UuidV7Generator(clock, new SecureRandom());
  }
}
