package ai.documind.api.auth;

import ai.documind.auth.application.AuthViews.AuthTokens;
import ai.documind.auth.application.AuthViews.ClientInfo;
import ai.documind.auth.application.AuthViews.RegisterCommand;
import ai.documind.auth.application.RegistrationService;
import ai.documind.auth.application.SessionService;
import ai.documind.common.error.DocumindException;
import ai.documind.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.InetAddress;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Registration and sign-in sessions. The refresh token travels only in an HttpOnly, Secure,
 * SameSite=Strict cookie scoped to {@value #COOKIE_PATH}: scripts cannot read it, and browsers send
 * it neither cross-site nor to other endpoints (threat model S3).
 */
@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

  static final String COOKIE_NAME = "documind_refresh";
  static final String COOKIE_PATH = "/api/v1/auth";

  private final RegistrationService registration;
  private final SessionService sessions;
  private final Clock clock;

  AuthController(RegistrationService registration, SessionService sessions, Clock clock) {
    this.registration = registration;
    this.sessions = sessions;
    this.clock = clock;
  }

  record RegisterRequest(
      @NotBlank @Email @Size(max = 254) String email,
      // Policy (length in characters and bytes) is checked by the service.
      @NotBlank @Size(max = 256) String password,
      @NotBlank @Size(max = 80) String displayName) {
    @Override
    public String toString() {
      return "RegisterRequest[email=" + email + "]";
    }
  }

  record LoginRequest(
      @NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 256) String password) {
    @Override
    public String toString() {
      return "LoginRequest[email=" + email + "]";
    }
  }

  record UserResponse(UUID id, String email, String displayName) {}

  record TokenResponse(String accessToken, String tokenType, long expiresIn) {}

  @PostMapping("/register")
  ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request) {
    var user =
        registration.register(
            new RegisterCommand(request.email(), request.password(), request.displayName()));
    return ResponseEntity.created(URI.create("/api/v1/me"))
        .body(new UserResponse(user.id(), user.email(), user.displayName()));
  }

  @PostMapping("/login")
  ResponseEntity<TokenResponse> login(
      @Valid @RequestBody LoginRequest request, HttpServletRequest http) {
    return withTokens(sessions.login(request.email(), request.password(), clientInfo(http)));
  }

  @PostMapping("/refresh")
  ResponseEntity<TokenResponse> refresh(
      @CookieValue(name = COOKIE_NAME, required = false) String refreshToken,
      HttpServletRequest http) {
    if (refreshToken == null || refreshToken.isBlank()) {
      throw new DocumindException(
          ErrorCode.UNAUTHENTICATED, "Your session has expired. Please sign in again.");
    }
    return withTokens(sessions.refresh(refreshToken, clientInfo(http)));
  }

  /** Always succeeds and clears the cookie, also when the session is already gone. */
  @PostMapping("/logout")
  ResponseEntity<Void> logout(
      @CookieValue(name = COOKIE_NAME, required = false) String refreshToken) {
    if (refreshToken != null && !refreshToken.isBlank()) {
      sessions.logout(refreshToken);
    }
    return ResponseEntity.noContent()
        .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString())
        .build();
  }

  private ResponseEntity<TokenResponse> withTokens(AuthTokens tokens) {
    Duration cookieLifetime = Duration.between(clock.instant(), tokens.refreshTokenExpiresAt());
    return ResponseEntity.ok()
        .header(HttpHeaders.SET_COOKIE, cookie(tokens.refreshToken(), cookieLifetime).toString())
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .body(
            new TokenResponse(tokens.accessToken(), "Bearer", tokens.accessTokenTtl().toSeconds()));
  }

  private static ResponseCookie cookie(String value, Duration maxAge) {
    return ResponseCookie.from(COOKIE_NAME, value)
        .httpOnly(true)
        .secure(true)
        .sameSite("Strict")
        .path(COOKIE_PATH)
        .maxAge(maxAge)
        .build();
  }

  /**
   * Remote address as seen by the container; behind the ALB this needs forwarded-header support.
   */
  private static ClientInfo clientInfo(HttpServletRequest http) {
    InetAddress ip;
    try {
      ip = InetAddress.ofLiteral(http.getRemoteAddr());
    } catch (IllegalArgumentException | NullPointerException e) {
      ip = null;
    }
    return new ClientInfo(http.getHeader(HttpHeaders.USER_AGENT), ip);
  }
}
