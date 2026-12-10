package ai.documind.auth.infrastructure;

import ai.documind.auth.application.AuthProperties;
import ai.documind.common.id.UuidV7Generator;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/**
 * Issues short-lived ES256 access tokens. Only the user ID ({@code sub}) is in the token: tenant
 * roles are loaded per request, so role changes take effect immediately (threat model §3).
 */
@Component
public class AccessTokenIssuer {

  private final JwtEncoder encoder;
  private final JwtKeys keys;
  private final AuthProperties.Jwt config;
  private final Clock clock;
  private final UuidV7Generator ids;

  AccessTokenIssuer(
      JwtEncoder encoder,
      JwtKeys keys,
      AuthProperties properties,
      Clock clock,
      UuidV7Generator ids) {
    this.encoder = encoder;
    this.keys = keys;
    this.config = properties.jwt();
    this.clock = clock;
    this.ids = ids;
  }

  public String issue(UUID userId) {
    Instant now = clock.instant();
    var claims =
        JwtClaimsSet.builder()
            .issuer(config.issuer())
            .audience(List.of(config.audience()))
            .subject(userId.toString())
            .issuedAt(now)
            .expiresAt(now.plus(config.accessTokenTtl()))
            .id(ids.next().toString())
            .build();
    var header =
        JwsHeader.with(SignatureAlgorithm.ES256).keyId(keys.signingKey().getKeyID()).build();
    return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
  }
}
