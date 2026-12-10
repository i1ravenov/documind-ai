package ai.documind.api.config;

import ai.documind.api.error.ProblemSecurityHandlers;
import ai.documind.tenant.application.MembershipLookup;
import org.mockito.Mockito;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * The production security setup for {@code @WebMvcTest} slices, which do not scan configuration.
 * Bearer tokens are rejected; slice tests authenticate with {@code @WithMockUser}.
 */
@TestConfiguration(proxyBeanMethods = false)
@Import({SecurityConfig.class, ProblemSecurityHandlers.class})
public class TestSecurityImports {

  /** Slice tests have no database; tenant URLs are not used there. */
  @Bean
  MembershipLookup membershipLookup() {
    return Mockito.mock(MembershipLookup.class);
  }

  @Bean
  JwtDecoder rejectingJwtDecoder() {
    return token -> {
      throw new BadJwtException("Bearer tokens are not accepted in slice tests");
    };
  }
}
