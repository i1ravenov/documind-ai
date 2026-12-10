package ai.documind.auth.infrastructure;

import ai.documind.auth.application.AuthProperties;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** JWT encoder/decoder over the same {@link JwtKeys}, and the password encoder (ADR-0006). */
@Configuration(proxyBeanMethods = false)
class AuthInfrastructureConfig {

  @Bean
  JwtKeys jwtKeys(AuthProperties properties) {
    return JwtKeys.from(properties.jwt());
  }

  @Bean
  JwtEncoder jwtEncoder(JwtKeys keys) {
    return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(keys.signingKey())));
  }

  /**
   * Accepts only ES256 tokens signed by a known key ({@code kid}), issued by us, for our audience,
   * unexpired, with a UUID subject. Nimbus' own claim checks are replaced by Spring's validators.
   */
  @Bean
  JwtDecoder jwtDecoder(JwtKeys keys, AuthProperties properties, Clock clock) {
    var processor = new DefaultJWTProcessor<SecurityContext>();
    processor.setJWSKeySelector(
        new JWSVerificationKeySelector<>(
            JWSAlgorithm.ES256, new ImmutableJWKSet<>(keys.verificationKeys())));
    processor.setJWTClaimsSetVerifier((claims, context) -> {});
    var decoder = new NimbusJwtDecoder(processor);

    var jwt = properties.jwt();
    var timestamps = new JwtTimestampValidator(jwt.clockSkew());
    timestamps.setClock(clock);
    OAuth2TokenValidator<Jwt> audience =
        new JwtClaimValidator<List<String>>(
            "aud", aud -> aud != null && aud.contains(jwt.audience()));
    decoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(
            timestamps, new JwtIssuerValidator(jwt.issuer()), audience, uuidSubject()));
    return decoder;
  }

  @Bean
  PasswordEncoder passwordEncoder(AuthProperties properties) {
    // Prefixed hashes ({bcrypt}…) allow a later move to Argon2id without forcing password resets.
    return new DelegatingPasswordEncoder(
        "bcrypt",
        Map.of("bcrypt", new BCryptPasswordEncoder(properties.password().bcryptStrength())));
  }

  private static OAuth2TokenValidator<Jwt> uuidSubject() {
    var error = new OAuth2Error("invalid_token", "The subject is not a user ID", null);
    return token -> {
      try {
        UUID.fromString(token.getSubject());
        return OAuth2TokenValidatorResult.success();
      } catch (IllegalArgumentException | NullPointerException e) {
        return OAuth2TokenValidatorResult.failure(error);
      }
    };
  }
}
