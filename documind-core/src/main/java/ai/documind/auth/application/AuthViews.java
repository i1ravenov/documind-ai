package ai.documind.auth.application;

import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Inputs and results of the auth use cases (immutable; entities never leave the application layer).
 */
public final class AuthViews {

  private AuthViews() {}

  public record RegisterCommand(String email, String password, String displayName) {
    @Override
    public String toString() {
      return "RegisterCommand[email=" + email + ", displayName=" + displayName + "]";
    }
  }

  /** Where a sign-in came from, stored with the refresh token. */
  public record ClientInfo(String userAgent, InetAddress ip) {
    private static final int MAX_USER_AGENT = 512;

    public ClientInfo {
      if (userAgent != null && userAgent.length() > MAX_USER_AGENT) {
        userAgent = userAgent.substring(0, MAX_USER_AGENT);
      }
    }
  }

  public record UserView(UUID id, String email, String displayName) {}

  public record MembershipView(UUID tenantId, String tenantName, String role) {}

  public record CurrentUserView(
      UUID id, String email, String displayName, List<MembershipView> memberships) {}

  /** The refresh token is a secret: only its hash is stored, and toString() hides it. */
  public record AuthTokens(
      String accessToken,
      Duration accessTokenTtl,
      String refreshToken,
      Instant refreshTokenExpiresAt) {
    @Override
    public String toString() {
      return "AuthTokens[accessTokenTtl=" + accessTokenTtl + "]";
    }
  }
}
