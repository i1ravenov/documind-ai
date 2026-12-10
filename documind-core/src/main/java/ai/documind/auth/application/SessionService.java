package ai.documind.auth.application;

import ai.documind.auth.application.AuthExceptions.InvalidCredentialsException;
import ai.documind.auth.application.AuthExceptions.InvalidSessionException;
import ai.documind.auth.application.AuthViews.AuthTokens;
import ai.documind.auth.application.AuthViews.ClientInfo;
import ai.documind.auth.domain.PasswordPolicy;
import ai.documind.auth.domain.RefreshToken;
import ai.documind.auth.domain.UserAccount;
import ai.documind.auth.infrastructure.AccessTokenIssuer;
import ai.documind.auth.infrastructure.OpaqueTokens;
import ai.documind.auth.infrastructure.RefreshTokenRepository;
import ai.documind.auth.infrastructure.UserAccountRepository;
import ai.documind.common.id.UuidV7Generator;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sign-in sessions: login with lockout, refresh-token rotation with reuse detection, logout.
 *
 * <p>Failures throw after updating state (failed-login counter, revoked token family), so those
 * transactions must commit anyway: hence {@code noRollbackFor}.
 */
@Service
public class SessionService {

  private static final Logger log = LoggerFactory.getLogger(SessionService.class);

  private final UserAccountRepository users;
  private final RefreshTokenRepository refreshTokens;
  private final PasswordEncoder passwordEncoder;
  private final AccessTokenIssuer accessTokens;
  private final AuthProperties properties;
  private final UuidV7Generator ids;
  private final Clock clock;
  private final String dummyHash;

  SessionService(
      UserAccountRepository users,
      RefreshTokenRepository refreshTokens,
      PasswordEncoder passwordEncoder,
      AccessTokenIssuer accessTokens,
      AuthProperties properties,
      UuidV7Generator ids,
      Clock clock) {
    this.users = users;
    this.refreshTokens = refreshTokens;
    this.passwordEncoder = passwordEncoder;
    this.accessTokens = accessTokens;
    this.properties = properties;
    this.ids = ids;
    this.clock = clock;
    // Checked against when the account does not exist, so response time does not reveal it.
    this.dummyHash = passwordEncoder.encode("timing-equalizer-" + UUID.randomUUID());
  }

  @Transactional(noRollbackFor = InvalidCredentialsException.class)
  public AuthTokens login(String email, String password, ClientInfo client) {
    Instant now = clock.instant();
    UserAccount user =
        users.findForUpdateByEmail(RegistrationService.normalizeEmail(email)).orElse(null);
    if (user == null || !user.canSignInAt(now)) {
      passwordMatches(password, dummyHash);
      throw new InvalidCredentialsException();
    }
    if (!passwordMatches(password, user.passwordHash())) {
      var lockout = properties.lockout();
      user.recordFailedLogin(
          now, lockout.maxAttempts(), lockout.baseDuration(), lockout.maxDuration());
      if (user.lockedUntil() != null && user.lockedUntil().isAfter(now)) {
        log.warn(
            "Account {} locked until {} after {} failed logins",
            user.id(),
            user.lockedUntil(),
            user.failedLogins());
      }
      throw new InvalidCredentialsException();
    }
    user.recordSuccessfulLogin(now);
    return issueTokens(user.id(), ids.next(), now, client).tokens();
  }

  /** Exchanges a refresh token for a new pair. A token can be used once; reuse ends the session. */
  @Transactional(noRollbackFor = InvalidSessionException.class)
  public AuthTokens refresh(String refreshToken, ClientInfo client) {
    Instant now = clock.instant();
    RefreshToken current =
        refreshTokens
            .findForUpdateByTokenHash(OpaqueTokens.hash(refreshToken))
            .orElseThrow(InvalidSessionException::new);
    if (current.isUsed()) {
      int revoked = refreshTokens.revokeFamily(current.familyId(), now);
      log.warn(
          "Refresh token reuse for user {}: session family {} revoked ({} active tokens)",
          current.userId(),
          current.familyId(),
          revoked);
      throw new InvalidSessionException();
    }
    if (current.isExpiredAt(now)) {
      throw new InvalidSessionException();
    }
    UserAccount user = users.findById(current.userId()).orElseThrow(InvalidSessionException::new);
    if (!user.canSignInAt(now)) {
      refreshTokens.revokeFamily(current.familyId(), now);
      throw new InvalidSessionException();
    }
    Issued next = issueTokens(user.id(), current.familyId(), now, client);
    current.rotateTo(next.refreshTokenId(), now);
    return next.tokens();
  }

  /** Ends the whole session (all rotations of this sign-in). Unknown tokens are ignored. */
  @Transactional
  public void logout(String refreshToken) {
    refreshTokens
        .findByTokenHash(OpaqueTokens.hash(refreshToken))
        .ifPresent(token -> refreshTokens.revokeFamily(token.familyId(), clock.instant()));
  }

  private record Issued(AuthTokens tokens, UUID refreshTokenId) {}

  private Issued issueTokens(UUID userId, UUID familyId, Instant now, ClientInfo client) {
    String secret = OpaqueTokens.generate();
    Instant expiresAt = now.plus(properties.refresh().ttl());
    var token =
        RefreshToken.issue(
            ids.next(),
            userId,
            OpaqueTokens.hash(secret),
            familyId,
            now,
            expiresAt,
            client.userAgent(),
            client.ip());
    refreshTokens.save(token);
    var tokens =
        new AuthTokens(
            accessTokens.issue(userId), properties.jwt().accessTokenTtl(), secret, expiresAt);
    return new Issued(tokens, token.id());
  }

  private boolean passwordMatches(String raw, String hash) {
    // bcrypt rejects input over 72 bytes; such a password can never match a stored hash.
    if (PasswordPolicy.exceedsMaxBytes(raw)) {
      passwordEncoder.matches("", hash);
      return false;
    }
    return passwordEncoder.matches(raw, hash);
  }
}
