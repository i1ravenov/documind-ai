package ai.documind.api.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.documind.common.audit.AuditEvent;
import ai.documind.support.PostgresTestcontainersConfiguration;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * DM-008: sign-in and membership events are recorded with actor, IP, user agent and trace ID, in
 * the same transaction as the change, without secrets; OWNERs and ADMINs can read their tenant's
 * log. (That the application role cannot change or delete entries is tested in TenantIsolationIT.)
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PostgresTestcontainersConfiguration.class)
class AuditApiIT {

  private static final String PASSWORD = "correct horse battery";

  @Autowired MockMvcTester mvc;
  @Autowired PostgreSQLContainer postgres;
  @Autowired ApplicationEventPublisher events;
  @Autowired PlatformTransactionManager transactionManager;

  private final JsonMapper json = JsonMapper.builder().build();

  /** Global (tenant-less) events are invisible to the application role, so tests read as owner. */
  private JdbcTemplate owner;

  @BeforeEach
  void schemaOwner() {
    owner =
        new JdbcTemplate(
            new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
  }

  // ---------- sign-in events ----------

  @Test
  void signInEventsCarryActorIpUserAgentAndTraceId() {
    String email = register();
    UUID userId = userId(email);
    String traceId = "audit-trace-" + UUID.randomUUID().toString().substring(0, 8);

    assertThat(
            mvc.post()
                .uri("/api/v1/auth/login")
                .header(HttpHeaders.USER_AGENT, "AuditTest/1.0")
                .header("X-Request-Id", traceId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD)))
                .exchange())
        .hasStatusOk();

    Map<String, Object> row =
        owner.queryForMap(
            "SELECT actor_id, tenant_id, host(ip) AS ip, user_agent, trace_id FROM audit_event"
                + " WHERE action = 'LOGIN_SUCCEEDED' AND actor_id = ?",
            userId);
    assertThat(row)
        .containsEntry("actor_id", userId)
        .containsEntry("tenant_id", null)
        .containsEntry("ip", "127.0.0.1")
        .containsEntry("user_agent", "AuditTest/1.0")
        .containsEntry("trace_id", traceId);
    assertThat(actions(userId)).contains("USER_REGISTERED", "LOGIN_SUCCEEDED");
  }

  @Test
  void failedSignInsAndLockoutAreRecordedWithoutPasswords() {
    String email = register();
    UUID userId = userId(email);
    for (int i = 0; i < 5; i++) {
      assertThat(login(email, "wrong password " + i)).hasStatus(401);
    }
    assertThat(actions(userId)).containsSubsequence("LOGIN_FAILED", "ACCOUNT_LOCKED");
    assertThat(
            owner.queryForList(
                "SELECT details->>'reason' FROM audit_event WHERE actor_id = ? AND action = 'LOGIN_FAILED'",
                String.class,
                userId))
        .containsOnly("BAD_PASSWORD");

    String unknown = "nobody-" + UUID.randomUUID() + "@example.test";
    assertThat(login(unknown, PASSWORD)).hasStatus(401);
    assertThat(
            owner.queryForObject(
                "SELECT details->>'reason' FROM audit_event WHERE details->>'email' = ?",
                String.class,
                unknown))
        .isEqualTo("UNKNOWN_ACCOUNT");

    assertThat(
            owner.queryForObject(
                "SELECT count(*) FROM audit_event WHERE details::text LIKE '%wrong password%'"
                    + " OR details::text LIKE ?",
                Integer.class, "%" + PASSWORD + "%"))
        .isZero();
  }

  @Test
  void refreshTokenReuseAndLogoutAreRecorded() {
    String email = register();
    var first = login(email, PASSWORD);
    String token = first.getResponse().getCookie("documind_refresh").getValue();
    var rotated = refresh(token);
    assertThat(rotated).hasStatusOk();
    assertThat(refresh(token)).hasStatus(401); // reuse

    String fresh = login(email, PASSWORD).getResponse().getCookie("documind_refresh").getValue();
    mvc.post().uri("/api/v1/auth/logout").cookie(new Cookie("documind_refresh", fresh)).exchange();

    assertThat(actions(userId(email))).contains("SESSION_REUSE_DETECTED", "LOGOUT");
  }

  // ---------- tenant events & the read API ----------

  @Test
  void membershipChangesAppearInTheTenantLogNewestFirst() {
    String ownerToken = accessToken(register());
    UUID tenant = createTenant(ownerToken);
    String inviteeEmail = register();
    String inviteeToken = accessToken(inviteeEmail);
    UUID invitee = userId(inviteeEmail);

    String acceptToken =
        (String)
            body(post(
                    "/api/v1/tenants/" + tenant + "/invitations",
                    ownerToken,
                    Map.of("email", inviteeEmail, "role", "MEMBER")))
                .get("acceptToken");
    assertThat(post("/api/v1/invitations/" + acceptToken + "/accept", inviteeToken, Map.of()))
        .hasStatusOk();
    assertThat(patch("/api/v1/tenants/" + tenant + "/members/" + invitee, ownerToken, "ADMIN"))
        .hasStatusOk();
    assertThat(
            mvc.delete()
                .uri("/api/v1/tenants/" + tenant + "/members/" + invitee)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                .exchange())
        .hasStatus(204);

    var log = get("/api/v1/tenants/" + tenant + "/audit-events", ownerToken);
    assertThat(log).hasStatusOk();
    assertThat(actionsIn(log))
        .containsExactly(
            "MEMBER_REMOVED",
            "MEMBER_ROLE_CHANGED",
            "INVITATION_ACCEPTED",
            "INVITATION_CREATED",
            "TENANT_CREATED");
    String raw = new String(log.getResponse().getContentAsByteArray());
    assertThat(raw)
        .contains("\"from\":\"MEMBER\"", "\"to\":\"ADMIN\"")
        .doesNotContain(acceptToken)
        .doesNotContain("127.0.0.1"); // IP and user agent are not exposed through the API
  }

  @Test
  void auditLogIsPagedAndFilterable() {
    String ownerToken = accessToken(register());
    UUID tenant = createTenant(ownerToken);
    for (int i = 0; i < 3; i++) {
      assertThat(patch("/api/v1/tenants/" + tenant, ownerToken, Map.of("name", "Name " + i)))
          .hasStatusOk();
    }
    String base = "/api/v1/tenants/" + tenant + "/audit-events";

    var page1 = get(base + "?limit=2", ownerToken);
    assertThat(actionsIn(page1)).containsExactly("TENANT_RENAMED", "TENANT_RENAMED");
    String cursor = (String) body(page1).get("nextCursor");
    assertThat(cursor).isNotNull();
    var page2 = get(base + "?limit=2&cursor=" + cursor, ownerToken);
    assertThat(actionsIn(page2)).containsExactly("TENANT_RENAMED", "TENANT_CREATED");
    assertThat(body(page2).get("nextCursor")).isNull();

    assertThat(actionsIn(get(base + "?action=TENANT_CREATED", ownerToken)))
        .containsExactly("TENANT_CREATED");
    assertThat(get(base + "?limit=1000", ownerToken)).hasStatus(400);
    assertThat(get(base + "?cursor=garbage", ownerToken)).hasStatus(400);
  }

  @Test
  void onlyOwnersAndAdminsReadTheLogAndOutsidersSeeNothing() {
    String ownerToken = accessToken(register());
    UUID tenant = createTenant(ownerToken);
    String memberEmail = register();
    owner.update(
        "INSERT INTO tenant_membership (tenant_id, user_id, role) VALUES (?, ?, 'MEMBER')",
        tenant,
        userId(memberEmail));

    String base = "/api/v1/tenants/" + tenant + "/audit-events";
    assertThat(get(base, accessToken(memberEmail))).hasStatus(403);
    assertThat(get(base, accessToken(register()))).hasStatus(404);
  }

  @Test
  void aRejectedChangeLeavesNoAuditEntry() {
    String ownerEmail = register();
    String ownerToken = accessToken(ownerEmail);
    UUID tenant = createTenant(ownerToken);
    // The sole owner cannot step down: 409, and nothing is recorded.
    assertThat(
            patch(
                "/api/v1/tenants/" + tenant + "/members/" + userId(ownerEmail),
                ownerToken,
                "MEMBER"))
        .hasStatus(409);
    assertThat(
            owner.queryForObject(
                "SELECT count(*) FROM audit_event WHERE tenant_id = ? AND action = 'MEMBER_ROLE_CHANGED'",
                Integer.class,
                tenant))
        .isZero();
  }

  @Test
  void entriesCommitAndRollBackWithTheirTransactionAndNeedOne() {
    String action = "TEST_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    var tx = new TransactionTemplate(transactionManager);

    assertThatThrownBy(
            () ->
                tx.executeWithoutResult(
                    s -> {
                      events.publishEvent(AuditEvent.global(action, null, null, null, Map.of()));
                      throw new IllegalStateException("business operation failed");
                    }))
        .hasMessage("business operation failed");
    assertThat(countOf(action)).as("rolled back with the operation").isZero();

    tx.executeWithoutResult(
        s -> events.publishEvent(AuditEvent.global(action, null, null, null, Map.of())));
    assertThat(countOf(action)).isOne();

    assertThatThrownBy(
            () -> events.publishEvent(AuditEvent.global(action, null, null, null, Map.of())))
        .hasMessageContaining("outside a transaction");
  }

  private int countOf(String action) {
    return owner.queryForObject(
        "SELECT count(*) FROM audit_event WHERE action = ?", Integer.class, action);
  }

  // ---------- helpers ----------

  private String register() {
    String email = "audit-" + UUID.randomUUID() + "@example.test";
    assertThat(
            post(
                "/api/v1/auth/register",
                null,
                Map.of("email", email, "password", PASSWORD, "displayName", "Audit")))
        .hasStatus(201);
    return email;
  }

  private UUID userId(String email) {
    return owner.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
  }

  private List<String> actions(UUID actor) {
    return owner.queryForList(
        "SELECT action FROM audit_event WHERE actor_id = ? ORDER BY id", String.class, actor);
  }

  @SuppressWarnings("unchecked")
  private List<String> actionsIn(MvcTestResult page) {
    var items = (List<Map<String, Object>>) body(page).get("items");
    return items.stream().map(i -> (String) i.get("action")).toList();
  }

  private UUID createTenant(String token) {
    var created =
        post(
            "/api/v1/tenants",
            token,
            Map.of("name", "Audited", "slug", "a-" + UUID.randomUUID().toString().substring(0, 8)));
    assertThat(created).hasStatus(201);
    return UUID.fromString((String) body(created).get("id"));
  }

  private MvcTestResult login(String email, String password) {
    return post("/api/v1/auth/login", null, Map.of("email", email, "password", password));
  }

  private String accessToken(String email) {
    var login = login(email, PASSWORD);
    assertThat(login).hasStatusOk();
    return (String) body(login).get("accessToken");
  }

  private MvcTestResult refresh(String token) {
    return mvc.post()
        .uri("/api/v1/auth/refresh")
        .cookie(new Cookie("documind_refresh", token))
        .exchange();
  }

  private MvcTestResult get(String uri, String token) {
    return mvc.get().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange();
  }

  private MvcTestResult post(String uri, String token, Map<String, String> body) {
    var request =
        mvc.post()
            .uri(uri)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body));
    if (token != null) {
      request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }
    return request.exchange();
  }

  private MvcTestResult patch(String uri, String token, String role) {
    return patch(uri, token, Map.of("role", role));
  }

  private MvcTestResult patch(String uri, String token, Map<String, String> body) {
    return mvc.patch()
        .uri(uri)
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(body))
        .exchange();
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> body(MvcTestResult result) {
    return json.readValue(result.getResponse().getContentAsByteArray(), Map.class);
  }
}
