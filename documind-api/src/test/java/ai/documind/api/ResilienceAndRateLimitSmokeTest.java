package ai.documind.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.bucket4j.Bucket;
import io.github.resilience4j.retry.annotation.Retry;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.TestPropertySource;

/**
 * DM-001 smoke: resilience4j-spring-boot4 auto-configuration applies {@code @Retry} via AOP on Boot
 * 4.1; Bucket4j works on Java 25.
 */
@SpringBootTest(classes = ResilienceAndRateLimitSmokeTest.Config.class)
@TestPropertySource(
    properties = {
      "resilience4j.retry.instances.smoke.max-attempts=3",
      "resilience4j.retry.instances.smoke.wait-duration=10ms"
    })
class ResilienceAndRateLimitSmokeTest {

  // A nested @Configuration (not @TestConfiguration) so Boot does not also load the full app.
  @Configuration(proxyBeanMethods = false)
  @ImportAutoConfiguration({
    org.springframework.boot.autoconfigure.aop.AopAutoConfiguration.class,
    io.github.resilience4j.springboot.retry.autoconfigure.RetryAutoConfiguration.class
  })
  static class Config {
    @Bean
    FlakyService flakyService() {
      return new FlakyService();
    }
  }

  static class FlakyService {
    private final AtomicInteger calls = new AtomicInteger();

    // Accessed through a method: fields of the AOP proxy are not the target's fields.
    public int calls() {
      return calls.get();
    }

    @Retry(name = "smoke")
    public String call() {
      if (calls.incrementAndGet() < 3) {
        throw new IllegalStateException("transient");
      }
      return "ok";
    }
  }

  @Autowired FlakyService service;

  @Test
  void retriesTransientFailures() {
    assertThat(service.call()).isEqualTo("ok");
    assertThat(service.calls()).isEqualTo(3);
  }

  @Test
  void bucket4jLimitsRequests() {
    Bucket bucket =
        Bucket.builder()
            .addLimit(limit -> limit.capacity(2).refillGreedy(2, Duration.ofMinutes(1)))
            .build();
    assertThat(bucket.tryConsume(1)).isTrue();
    assertThat(bucket.tryConsume(1)).isTrue();
    assertThat(bucket.tryConsume(1)).isFalse();
  }
}
