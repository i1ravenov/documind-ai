package ai.documind.api.tenant;

import static org.assertj.core.api.Assertions.assertThat;

import ai.documind.auth.infrastructure.AccessTokenIssuer;
import ai.documind.support.PostgresTestcontainersConfiguration;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * DM-006: tenants, memberships, invitations. The role matrix (PRD §6) is checked for every actor,
 * including an outsider, who must not even learn that the tenant exists (404).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PostgresTestcontainersConfiguration.class)
class TenantApiIT {

  @Autowired MockMvcTester mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired AccessTokenIssuer tokens;
  @Autowired PostgreSQLContainer postgres;

  private final JsonMapper json = JsonMapper.builder().build();
  private JdbcTemplate owner;

  @BeforeEach
  void schemaOwner() {
    owner =
        new JdbcTemplate(
            new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
  }

  // ---------- role matrix ----------

  enum Actor {
    OWNER,
    ADMIN,
    MEMBER,
    OUTSIDER
  }

  /** A tenant with one user per role, plus a MEMBER and an ADMIN to act on. */
  record Fixture(UUID tenant, Map<Actor, UUID> actors, UUID targetMember, UUID targetAdmin) {}

  enum Action {
    GET_TENANT(200, 200, 200, 404),
    RENAME_TENANT(200, 403, 403, 404),
    LIST_MEMBERS(200, 200, 200, 404),
    INVITE_MEMBER(201, 201, 403, 404),
    INVITE_ADMIN(201, 403, 403, 404),
    LIST_INVITATIONS(200, 200, 403, 404),
    PROMOTE_MEMBER_TO_ADMIN(200, 403, 403, 404),
    PROMOTE_MEMBER_TO_OWNER(200, 403, 403, 404),
    DEMOTE_ADMIN(200, 403, 403, 404),
    REMOVE_MEMBER(204, 204, 403, 404),
    REMOVE_ADMIN(204, 403, 403, 404);

    final int[] expected;

    Action(int... expected) {
      this.expected = expected;
    }
  }

  @ParameterizedTest
  @EnumSource(Action.class)
  void roleMatrix(Action action) {
    var soft = new SoftAssertions();
    for (Actor actor : Actor.values()) {
      Fixture f = fixture(); // fresh: several actions change membership
      String token = tokens.issue(f.actors().get(actor));
      int status = perform(action, f, token).getResponse().getStatus();
      soft.assertThat(status)
          .as("%s by %s", action, actor)
          .isEqualTo(action.expected[actor.ordinal()]);
    }
    soft.assertAll();
  }

  private MvcTestResult perform(Action action, Fixture f, String token) {
    String base = "/api/v1/tenants/" + f.tenant();
    return switch (action) {
      case GET_TENANT -> get(base, token);
      case RENAME_TENANT -> patch(base, token, Map.of("name", "Renamed"));
      case LIST_MEMBERS -> get(base + "/members", token);
      case INVITE_MEMBER -> post(base + "/invitations", token, invite("MEMBER"));
      case INVITE_ADMIN -> post(base + "/invitations", token, invite("ADMIN"));
      case LIST_INVITATIONS -> get(base + "/invitations", token);
      case PROMOTE_MEMBER_TO_ADMIN ->
          patch(base + "/members/" + f.targetMember(), token, Map.of("role", "ADMIN"));
      case PROMOTE_MEMBER_TO_OWNER ->
          patch(base + "/members/" + f.targetMember(), token, Map.of("role", "OWNER"));
      case DEMOTE_ADMIN ->
          patch(base + "/members/" + f.targetAdmin(), token, Map.of("role", "MEMBER"));
      case REMOVE_MEMBER -> delete(base + "/members/" + f.targetMember(), token);
      case REMOVE_ADMIN -> delete(base + "/members/" + f.targetAdmin(), token);
    };
  }

  private static Map<String, String> invite(String role) {
    return Map.of("email", "invitee-" + UUID.randomUUID() + "@example.test", "role", role);
  }

  // ---------- tenants ----------

  @Test
  void creatorBecomesOwnerAndSeesTheTenantInMe() {
    UUID user = user();
    String slug = "acme-" + shortId();
    var created = post("/api/v1/tenants", tokens.issue(user), Map.of("name", "Acme", "slug", slug));

    assertThat(created).hasStatus(201);
    Map<String, Object> tenant = body(created);
    assertThat(tenant).containsEntry("slug", slug).containsEntry("myRole", "OWNER");
    assertThat(created.getResponse().getHeader(HttpHeaders.LOCATION))
        .endsWith("/api/v1/tenants/" + tenant.get("id"));

    assertThat(get("/api/v1/me", tokens.issue(user)))
        .bodyJson()
        .extractingPath("$.memberships[0].role")
        .isEqualTo("OWNER");
  }

  @Test
  void slugsAreUniqueAcrossAllTenantsAndValidated() {
    String slug = "taken-" + shortId();
    assertThat(post("/api/v1/tenants", tokens.issue(user()), Map.of("name", "A", "slug", slug)))
        .hasStatus(201);
    // Another user cannot see the first tenant, but the slug is still taken.
    assertThat(post("/api/v1/tenants", tokens.issue(user()), Map.of("name", "B", "slug", slug)))
        .hasStatus(409);
    assertThat(
            post(
                "/api/v1/tenants",
                tokens.issue(user()),
                Map.of("name", "C", "slug", "Not A Slug!")))
        .hasStatus(400);
  }

  @Test
  void unknownTenantAndForeignTenantLookTheSame() {
    Fixture f = fixture();
    String outsider = tokens.issue(f.actors().get(Actor.OUTSIDER));
    var foreign = get("/api/v1/tenants/" + f.tenant(), outsider);
    var unknown = get("/api/v1/tenants/" + UUID.randomUUID(), outsider);
    assertThat(foreign).hasStatus(404);
    assertThat(unknown).hasStatus(404);
    assertThat(body(foreign).get("detail")).isEqualTo(body(unknown).get("detail"));
  }

  // ---------- last owner ----------

  @Test
  void theLastOwnerCannotLeaveOrStepDown() {
    Fixture f = fixture();
    UUID soleOwner = f.actors().get(Actor.OWNER);
    String token = tokens.issue(soleOwner);
    String self = "/api/v1/tenants/" + f.tenant() + "/members/" + soleOwner;

    assertThat(patch(self, token, Map.of("role", "ADMIN"))).hasStatus(409);
    assertThat(delete(self, token)).hasStatus(409);

    // With a second owner, the first may leave.
    assertThat(
            patch(
                "/api/v1/tenants/" + f.tenant() + "/members/" + f.targetMember(),
                token,
                Map.of("role", "OWNER")))
        .hasStatusOk();
    assertThat(delete(self, token)).hasStatus(204);
    assertThat(get("/api/v1/tenants/" + f.tenant(), token)).hasStatus(404);
  }

  @Test
  void membersMayLeave() {
    Fixture f = fixture();
    UUID member = f.actors().get(Actor.MEMBER);
    assertThat(delete("/api/v1/tenants/" + f.tenant() + "/members/" + member, tokens.issue(member)))
        .hasStatus(204);
  }

  @RepeatedTest(5)
  void twoOwnersDemotingEachOtherAtOnceLeaveExactlyOneOwner() throws Exception {
    Fixture f = fixture();
    UUID first = f.actors().get(Actor.OWNER);
    UUID second = f.targetAdmin();
    owner.update(
        "UPDATE tenant_membership SET role = 'OWNER' WHERE tenant_id = ? AND user_id = ?",
        f.tenant(),
        second);

    var start = new CountDownLatch(1);
    List<Future<Integer>> results = new ArrayList<>();
    try (var pool = Executors.newFixedThreadPool(2)) {
      for (UUID[] pair : new UUID[][] {{first, second}, {second, first}}) {
        results.add(
            pool.submit(
                () -> {
                  start.await();
                  return patch(
                          "/api/v1/tenants/" + f.tenant() + "/members/" + pair[1],
                          tokens.issue(pair[0]),
                          Map.of("role", "MEMBER"))
                      .getResponse()
                      .getStatus();
                }));
      }
      start.countDown();
    }
    List<Integer> statuses = new ArrayList<>();
    for (var r : results) {
      statuses.add(r.get());
    }

    // One demotion wins. The loser was demoted first, so it is no longer allowed (403), or it
    // would remove the last owner (409).
    assertThat(statuses).containsOnlyOnce(200).anyMatch(s -> s == 403 || s == 409);
    assertThat(
            owner.queryForObject(
                "SELECT count(*) FROM tenant_membership WHERE tenant_id = ? AND role = 'OWNER'",
                Integer.class,
                f.tenant()))
        .isEqualTo(1);
  }

  // ---------- invitations ----------

  @Test
  void invitationFlowFromInviteToMembership() {
    Fixture f = fixture();
    String ownerToken = tokens.issue(f.actors().get(Actor.OWNER));
    String email = "new-" + shortId() + "@example.test";
    String invitations = "/api/v1/tenants/" + f.tenant() + "/invitations";

    var created =
        post(invitations, ownerToken, Map.of("email", email.toUpperCase(), "role", "ADMIN"));
    assertThat(created).hasStatus(201);
    String acceptToken = (String) body(created).get("acceptToken");
    assertThat(acceptToken).startsWith(f.tenant() + ".");
    assertThat(body(created)).containsEntry("email", email).containsEntry("status", "PENDING");

    // Only the token's hash is stored; the token is not shown in the list.
    assertThat(
            new String(
                get(invitations, ownerToken).getResponse().getContentAsByteArray(),
                StandardCharsets.UTF_8))
        .contains(email)
        .doesNotContain(acceptToken);
    assertThat(post(invitations, ownerToken, Map.of("email", email, "role", "MEMBER")))
        .as("one pending invitation per email")
        .hasStatus(409);

    // Someone else holding the link cannot use it.
    assertThat(
            post("/api/v1/invitations/" + acceptToken + "/accept", tokens.issue(user()), Map.of()))
        .hasStatus(403);

    UUID invitee = user(email);
    var accepted =
        post("/api/v1/invitations/" + acceptToken + "/accept", tokens.issue(invitee), Map.of());
    assertThat(accepted).hasStatusOk();
    assertThat(body(accepted)).containsEntry("role", "ADMIN").containsEntry("email", email);
    assertThat(get("/api/v1/tenants/" + f.tenant(), tokens.issue(invitee))).hasStatusOk();

    // Accepting twice is harmless; inviting an existing member is a conflict.
    assertThat(
            post("/api/v1/invitations/" + acceptToken + "/accept", tokens.issue(invitee), Map.of()))
        .hasStatusOk();
    assertThat(post(invitations, ownerToken, Map.of("email", email, "role", "MEMBER")))
        .hasStatus(409);
  }

  @Test
  void expiredForgedOrMalformedInvitationTokensAreRejected() {
    Fixture f = fixture();
    String ownerToken = tokens.issue(f.actors().get(Actor.OWNER));
    String email = "late-" + shortId() + "@example.test";
    String acceptToken =
        (String)
            body(post(
                    "/api/v1/tenants/" + f.tenant() + "/invitations",
                    ownerToken,
                    Map.of("email", email, "role", "MEMBER")))
                .get("acceptToken");
    UUID invitee = user(email);
    String inviteeToken = tokens.issue(invitee);

    // Same secret, another tenant's ID: row-level security finds nothing.
    String secret = acceptToken.substring(acceptToken.indexOf('.') + 1);
    assertThat(
            post(
                "/api/v1/invitations/" + UUID.randomUUID() + "." + secret + "/accept",
                inviteeToken,
                Map.of()))
        .hasStatus(404);
    assertThat(post("/api/v1/invitations/not-a-token/accept", inviteeToken, Map.of()))
        .hasStatus(404);

    owner.update(
        "UPDATE tenant_invitation SET expires_at = now() - interval '1 minute' WHERE tenant_id = ?",
        f.tenant());
    assertThat(post("/api/v1/invitations/" + acceptToken + "/accept", inviteeToken, Map.of()))
        .hasStatus(410);
    // An expired invitation does not block a new one.
    assertThat(
            post(
                "/api/v1/tenants/" + f.tenant() + "/invitations",
                ownerToken,
                Map.of("email", email, "role", "MEMBER")))
        .hasStatus(201);
  }

  // ---------- fixtures & helpers ----------

  private Fixture fixture() {
    UUID ownerId = user();
    UUID tenant =
        UUID.fromString(
            (String)
                body(post(
                        "/api/v1/tenants",
                        tokens.issue(ownerId),
                        Map.of("name", "Tenant", "slug", "t-" + shortId())))
                    .get("id"));
    UUID admin = member(tenant, "ADMIN");
    UUID member = member(tenant, "MEMBER");
    UUID targetMember = member(tenant, "MEMBER");
    UUID targetAdmin = member(tenant, "ADMIN");
    return new Fixture(
        tenant,
        Map.of(
            Actor.OWNER, ownerId, Actor.ADMIN, admin, Actor.MEMBER, member, Actor.OUTSIDER, user()),
        targetMember,
        targetAdmin);
  }

  private UUID member(UUID tenant, String role) {
    UUID user = user();
    owner.update(
        "INSERT INTO tenant_membership (tenant_id, user_id, role) VALUES (?, ?, ?)",
        tenant,
        user,
        role);
    return user;
  }

  private UUID user() {
    return user("user-" + UUID.randomUUID() + "@example.test");
  }

  private UUID user(String email) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO app_user (id, email, password_hash, display_name) VALUES (?, ?, 'x', 'User')",
        id,
        email);
    return id;
  }

  private static String shortId() {
    return UUID.randomUUID().toString().substring(0, 8);
  }

  private MvcTestResult get(String uri, String token) {
    return mvc.get().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange();
  }

  private MvcTestResult delete(String uri, String token) {
    return mvc.delete().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange();
  }

  private MvcTestResult post(String uri, String token, Map<String, String> body) {
    return mvc.post()
        .uri(uri)
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(body))
        .exchange();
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
