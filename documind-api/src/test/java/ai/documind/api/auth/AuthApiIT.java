package ai.documind.api.auth;

import static org.assertj.core.api.Assertions.assertThat;

import ai.documind.auth.infrastructure.JwtKeys;
import ai.documind.auth.infrastructure.OpaqueTokens;
import ai.documind.support.PostgresTestcontainersConfiguration;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * DM-005: registration, login, lockout, refresh rotation with reuse detection, logout, and access
 * token validation, end to end against PostgreSQL as the application role.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PostgresTestcontainersConfiguration.class)
class AuthApiIT {

  private static final String PASSWORD = "correct horse battery";
  private static final String COOKIE = AuthController.COOKIE_NAME;

  @Autowired MockMvcTester mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired JwtEncoder jwtEncoder;
  @Autowired JwtKeys jwtKeys;
  @Autowired PostgreSQLContainer postgres;

  private final JsonMapper json = JsonMapper.builder().build();

  // ---------- registration ----------

  @Test
  void registersAUserAndRejectsTheSameEmailInAnyCase() {
    String email = uniqueEmail();
    var created = register(email, PASSWORD);
    assertThat(created).hasStatus(201);
    Map<String, Object> body = body(created);
    assertThat(body).containsEntry("email", email).containsKey("id").doesNotContainKey("password");
    assertThat(
            jdbc.queryForObject(
                "SELECT password_hash FROM app_user WHERE email = ?", String.class, email))
        .startsWith("{bcrypt}$2");

    assertProblem(register(email.toUpperCase(), PASSWORD), 409, "CONFLICT");
  }

  @Test
  void rejectsWeakPasswordsAndInvalidInput() {
    var weak = register(uniqueEmail(), "short");
    assertProblem(weak, 400, "VALIDATION_FAILED");
    assertThat(body(weak).get("errors").toString()).contains("password");

    assertProblem(register("not-an-email", PASSWORD), 400, "VALIDATION_FAILED");
  }

  // ---------- login & access token ----------

  @Test
  void loginIssuesAnAccessTokenAndASecureRefreshCookie() {
    String email = registered();
    var login = login(email, PASSWORD);

    assertThat(login).hasStatusOk();
    Map<String, Object> tokens = body(login);
    assertThat(tokens).containsEntry("tokenType", "Bearer").containsEntry("expiresIn", 900);
    assertThat(login.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
    String setCookie = login.getResponse().getHeader(HttpHeaders.SET_COOKIE);
    assertThat(setCookie)
        .startsWith(COOKIE + "=")
        .contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/api/v1/auth")
        // 7 days, minus the milliseconds between issuing the token and writing the cookie.
        .containsPattern("Max-Age=60479[0-9]");

    var me = me((String) tokens.get("accessToken"));
    assertThat(me).hasStatusOk();
    assertThat(body(me)).containsEntry("email", email).containsEntry("memberships", List.of());
  }

  @Test
  void wrongPasswordAndUnknownAccountGetTheSameAnswer() {
    String email = registered();
    var wrong = login(email, "wrong password!!");
    var unknown = login(uniqueEmail(), PASSWORD);
    assertProblem(wrong, 401, "UNAUTHENTICATED");
    assertProblem(unknown, 401, "UNAUTHENTICATED");
    assertThat(body(wrong).get("detail")).isEqualTo(body(unknown).get("detail"));
  }

  @Test
  void locksTheAccountAfterFiveFailuresEvenForTheCorrectPassword() {
    String email = registered();
    for (int i = 0; i < 5; i++) {
      assertProblem(login(email, "wrong password!!"), 401, "UNAUTHENTICATED");
    }
    assertProblem(login(email, PASSWORD), 401, "UNAUTHENTICATED");
    assertThat(
            jdbc.queryForObject(
                "SELECT locked_until > now() FROM app_user WHERE email = ?", Boolean.class, email))
        .isTrue();

    // Once the lock expires, the correct password works and the counter resets.
    jdbc.update(
        "UPDATE app_user SET locked_until = now() - interval '1 second' WHERE email = ?", email);
    assertThat(login(email, PASSWORD)).hasStatusOk();
    assertThat(
            jdbc.queryForObject(
                "SELECT failed_logins FROM app_user WHERE email = ?", Integer.class, email))
        .isZero();
  }

  @Test
  void protectedEndpointsRejectMissingTamperedExpiredAndForeignTokens() throws Exception {
    assertProblem(mvc.get().uri("/api/v1/me").exchange(), 401, "UNAUTHENTICATED");

    String valid = accessToken(registered());
    String tampered =
        valid.substring(0, valid.length() - 4) + flip(valid.substring(valid.length() - 4));
    assertProblem(me(tampered), 401, "UNAUTHENTICATED");

    UUID user = UUID.randomUUID();
    Instant past = Instant.now().minus(Duration.ofHours(1));
    assertProblem(
        me(signedWithOurKey(user, "documind-api", past, past.plusSeconds(60))),
        401,
        "UNAUTHENTICATED");
    assertProblem(
        me(signedWithOurKey(user, "another-api", Instant.now(), Instant.now().plusSeconds(60))),
        401,
        "UNAUTHENTICATED");

    // Correct claims, but signed with a key the API does not know.
    var foreignKey = new ECKeyGenerator(Curve.P_256).keyIDFromThumbprint(true).generate();
    var foreign = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(foreignKey)));
    String forged =
        foreign
            .encode(
                JwtEncoderParameters.from(
                    JwsHeader.with(SignatureAlgorithm.ES256).keyId(foreignKey.getKeyID()).build(),
                    claims(user, "documind-api", Instant.now(), Instant.now().plusSeconds(60))))
            .getTokenValue();
    assertProblem(me(forged), 401, "UNAUTHENTICATED");

    // Unsigned token ("alg": "none").
    String header = b64("{\"alg\":\"none\"}");
    String payload =
        b64(
            "{\"sub\":\""
                + user
                + "\",\"iss\":\"documind\",\"aud\":\"documind-api\",\"exp\":"
                + Instant.now().plusSeconds(60).getEpochSecond()
                + "}");
    assertProblem(me(header + "." + payload + "."), 401, "UNAUTHENTICATED");
  }

  // ---------- refresh & logout ----------

  @Test
  void refreshRotatesTheTokenAndReuseRevokesTheWholeSession() {
    String email = registered();
    String first = refreshCookie(login(email, PASSWORD));

    var rotated = refresh(first);
    assertThat(rotated).hasStatusOk();
    String second = refreshCookie(rotated);
    assertThat(second).isNotEqualTo(first);
    assertThat(me((String) body(rotated).get("accessToken"))).hasStatusOk();

    // The first token was copied by an attacker and is used again: the session ends for everyone.
    assertProblem(refresh(first), 401, "UNAUTHENTICATED");
    assertProblem(refresh(second), 401, "UNAUTHENTICATED");
  }

  @Test
  void expiredOrMissingRefreshTokenIsRejected() {
    String token = refreshCookie(login(registered(), PASSWORD));
    jdbc.update(
        "UPDATE refresh_token SET expires_at = now() - interval '1 second' WHERE token_hash = ?",
        (Object) OpaqueTokens.hash(token));
    assertProblem(refresh(token), 401, "UNAUTHENTICATED");
    assertProblem(mvc.post().uri("/api/v1/auth/refresh").exchange(), 401, "UNAUTHENTICATED");
  }

  @Test
  void logoutEndsTheSessionAndClearsTheCookie() {
    String token = refreshCookie(login(registered(), PASSWORD));

    var logout = mvc.post().uri("/api/v1/auth/logout").cookie(new Cookie(COOKIE, token)).exchange();
    assertThat(logout).hasStatus(204);
    assertThat(logout.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");

    assertProblem(refresh(token), 401, "UNAUTHENTICATED");
    // Logging out twice, or without a cookie, is harmless.
    assertThat(mvc.post().uri("/api/v1/auth/logout").exchange()).hasStatus(204);
  }

  // ---------- current user ----------

  @Test
  void meListsOnlyTheUsersOwnMemberships() {
    String email = registered();
    UUID userId = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
    UUID otherUser =
        jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, registered());
    var owner =
        new JdbcTemplate(
            new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
    UUID mine = UUID.randomUUID();
    UUID theirs = UUID.randomUUID();
    owner.update(
        "INSERT INTO tenant (id, name, slug, created_by) VALUES (?, 'Acme', ?, ?), (?, 'Other', ?, ?)",
        mine,
        "acme-" + mine.toString().substring(0, 8),
        userId,
        theirs,
        "other-" + theirs.toString().substring(0, 8),
        otherUser);
    owner.update(
        "INSERT INTO tenant_membership (tenant_id, user_id, role) VALUES (?, ?, 'OWNER'), (?, ?, 'OWNER')",
        mine,
        userId,
        theirs,
        otherUser);

    var me = me(accessToken(email));
    assertThat(me).hasStatusOk();
    assertThat(me)
        .bodyJson()
        .extractingPath("$.memberships[*].tenantId")
        .asArray()
        .containsExactly(mine.toString());
  }

  // ---------- helpers ----------

  private static String uniqueEmail() {
    return "user-" + UUID.randomUUID() + "@example.test";
  }

  private String registered() {
    String email = uniqueEmail();
    assertThat(register(email, PASSWORD)).hasStatus(201);
    return email;
  }

  private MvcTestResult register(String email, String password) {
    return post(
        "/api/v1/auth/register",
        Map.of("email", email, "password", password, "displayName", "Test User"));
  }

  private MvcTestResult login(String email, String password) {
    return post("/api/v1/auth/login", Map.of("email", email, "password", password));
  }

  private String accessToken(String email) {
    var login = login(email, PASSWORD);
    assertThat(login).hasStatusOk();
    return (String) body(login).get("accessToken");
  }

  private MvcTestResult refresh(String token) {
    return mvc.post().uri("/api/v1/auth/refresh").cookie(new Cookie(COOKIE, token)).exchange();
  }

  private MvcTestResult me(String accessToken) {
    return mvc.get()
        .uri("/api/v1/me")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
        .exchange();
  }

  private MvcTestResult post(String uri, Map<String, String> body) {
    return mvc.post()
        .uri(uri)
        .contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(body))
        .exchange();
  }

  private static String refreshCookie(MvcTestResult result) {
    assertThat(result).hasStatusOk();
    Cookie cookie = result.getResponse().getCookie(COOKIE);
    assertThat(cookie).isNotNull();
    return cookie.getValue();
  }

  private String signedWithOurKey(UUID user, String audience, Instant issued, Instant expires) {
    // Signed with the API's real key, so only the claims make it invalid.
    var header =
        JwsHeader.with(SignatureAlgorithm.ES256).keyId(jwtKeys.signingKey().getKeyID()).build();
    return jwtEncoder
        .encode(JwtEncoderParameters.from(header, claims(user, audience, issued, expires)))
        .getTokenValue();
  }

  private static JwtClaimsSet claims(UUID user, String audience, Instant issued, Instant expires) {
    return JwtClaimsSet.builder()
        .issuer("documind")
        .audience(List.of(audience))
        .subject(user.toString())
        .issuedAt(issued)
        .expiresAt(expires)
        .build();
  }

  private static String flip(String s) {
    char[] chars = s.toCharArray();
    chars[0] = chars[0] == 'A' ? 'B' : 'A';
    return new String(chars);
  }

  private static String b64(String s) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(s.getBytes());
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> body(MvcTestResult result) {
    return json.readValue(result.getResponse().getContentAsByteArray(), Map.class);
  }

  private void assertProblem(MvcTestResult result, int status, String errorCode) {
    assertThat(result).hasStatus(status);
    assertThat(result).contentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(body(result)).containsEntry("errorCode", errorCode);
  }
}
