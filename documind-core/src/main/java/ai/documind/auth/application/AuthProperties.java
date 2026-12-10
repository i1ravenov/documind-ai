package ai.documind.auth.application;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Authentication settings (ADR-0006). Secrets come from environment variables, see application.yml.
 */
@Validated
@ConfigurationProperties("documind.auth")
public record AuthProperties(
    @Valid @DefaultValue Jwt jwt,
    @Valid @DefaultValue Refresh refresh,
    @Valid @DefaultValue Lockout lockout,
    @Valid @DefaultValue Password password) {

  /**
   * @param signingKey PEM (PKCS#8) EC P-256 private key; the key ID is its RFC 7638 thumbprint
   * @param publicKey PEM public key matching {@code signingKey}
   * @param previousPublicKeys PEM public keys of retired signing keys, still accepted for
   *     verification until their last tokens expire (key rotation)
   * @param allowEphemeralKey generate a throw-away key when none is configured (local/test only;
   *     tokens become invalid on restart)
   */
  public record Jwt(
      @NotBlank @DefaultValue("documind") String issuer,
      @NotBlank @DefaultValue("documind-api") String audience,
      @DefaultValue("15m") Duration accessTokenTtl,
      @DefaultValue("30s") Duration clockSkew,
      String signingKey,
      String publicKey,
      @DefaultValue List<String> previousPublicKeys,
      @DefaultValue("false") boolean allowEphemeralKey) {}

  public record Refresh(@DefaultValue("7d") Duration ttl) {}

  /** Progressive lockout: every {@code maxAttempts} consecutive failures lock for twice as long. */
  public record Lockout(
      @Min(1) @DefaultValue("5") int maxAttempts,
      @DefaultValue("15m") Duration baseDuration,
      @DefaultValue("24h") Duration maxDuration) {}

  /** {@code bcryptStrength} is lowered only in tests; production uses 12 (ADR-0006). */
  public record Password(
      @Min(4) @Max(31) @DefaultValue("12") int bcryptStrength,
      @Min(8) @DefaultValue("12") int minLength) {}
}
