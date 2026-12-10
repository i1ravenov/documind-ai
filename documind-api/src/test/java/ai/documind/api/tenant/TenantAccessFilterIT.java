package ai.documind.api.tenant;

import static org.assertj.core.api.Assertions.assertThat;

import ai.documind.auth.infrastructure.AccessTokenIssuer;
import ai.documind.common.tenant.TenantContext;
import ai.documind.support.PostgresTestcontainersConfiguration;
import ai.documind.tenant.application.MembershipLookup;
import ai.documind.tenant.domain.TenantRole;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
 * DM-007: the tenant access filter admits only members (404 otherwise), takes the tenant from the
 * path only, and its membership cache is evicted when memberships change.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PostgresTestcontainersConfiguration.class)
class TenantAccessFilterIT {

  @Autowired MockMvcTester mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired AccessTokenIssuer tokens;
  @Autowired MembershipLookup lookup;
  @Autowired PostgreSQLContainer postgres;

  private final JsonMapper json = JsonMapper.builder().build();
  private JdbcTemplate owner;
  private UUID ownerId;
  private UUID memberId;
  private UUID tenant;

  @BeforeEach
  void tenantWithOwnerAndMember() {
    owner =
        new JdbcTemplate(
            new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
    ownerId = user();
    memberId = user();
    tenant = createTenant(ownerId);
    owner.update(
        "INSERT INTO tenant_membership (tenant_id, user_id, role) VALUES (?, ?, 'MEMBER')",
        tenant,
        memberId);
  }

  @Test
  void anonymousRequestsAre401NotAHintAboutTheTenant() {
    assertThat(mvc.get().uri("/api/v1/tenants/" + tenant).exchange()).hasStatus(401);
  }

  @Test
  void malformedTenantIdIsNotFound() {
    var result = get("/api/v1/tenants/not-a-uuid/members", memberId);
    assertThat(result).hasStatus(404);
    assertThat(body(result)).containsEntry("errorCode", "NOT_FOUND");
  }

  @Test
  void removedMemberLosesAccessOnTheNextRequest() {
    assertThat(get("/api/v1/tenants/" + tenant, memberId)).hasStatusOk(); // now cached
    assertThat(roleOf(memberId)).contains(TenantRole.MEMBER);

    assertThat(delete("/api/v1/tenants/" + tenant + "/members/" + memberId, ownerId))
        .hasStatus(204);

    assertThat(roleOf(memberId)).as("evicted after commit").isEmpty();
    assertThat(get("/api/v1/tenants/" + tenant, memberId)).hasStatus(404);
  }

  @Test
  void roleChangesAreVisibleImmediately() {
    assertThat(get("/api/v1/tenants/" + tenant, memberId)).hasStatusOk();
    assertThat(
            patch(
                "/api/v1/tenants/" + tenant + "/members/" + memberId,
                ownerId,
                Map.of("role", "ADMIN")))
        .hasStatusOk();
    assertThat(roleOf(memberId)).contains(TenantRole.ADMIN);
    // As ADMIN the former member may now list invitations.
    assertThat(get("/api/v1/tenants/" + tenant + "/invitations", memberId)).hasStatusOk();
  }

  @Test
  void aStaleCacheEntryDoesNotGrantAccessBecauseServicesCheckTheDatabase() {
    assertThat(get("/api/v1/tenants/" + tenant, memberId)).hasStatusOk(); // cached
    // Removed behind the application's back: no eviction happens.
    owner.update(
        "DELETE FROM tenant_membership WHERE tenant_id = ? AND user_id = ?", tenant, memberId);

    assertThat(roleOf(memberId)).as("still cached").contains(TenantRole.MEMBER);
    assertThat(get("/api/v1/tenants/" + tenant, memberId)).hasStatus(404);
    assertThat(get("/api/v1/tenants/" + tenant + "/members", memberId)).hasStatus(404);
  }

  @Test
  void aTenantIdInTheBodyIsIgnored() {
    UUID otherTenant = createTenant(ownerId); // the caller owns both
    String email = "invitee-" + UUID.randomUUID() + "@example.test";

    var invited =
        post(
            "/api/v1/tenants/" + tenant + "/invitations",
            ownerId,
            Map.of("email", email, "role", "MEMBER", "tenantId", otherTenant.toString()));

    assertThat(invited).hasStatus(201);
    assertThat(
            owner.queryForList(
                "SELECT tenant_id FROM tenant_invitation WHERE email = ?", UUID.class, email))
        .containsExactly(tenant);
  }

  // ---------- helpers ----------

  private Optional<TenantRole> roleOf(UUID user) {
    return TenantContext.user(user).call(() -> lookup.roleOf(tenant, user));
  }

  private UUID createTenant(UUID creator) {
    var created =
        post(
            "/api/v1/tenants",
            creator,
            Map.of("name", "Tenant", "slug", "t-" + UUID.randomUUID().toString().substring(0, 8)));
    assertThat(created).hasStatus(201);
    return UUID.fromString((String) body(created).get("id"));
  }

  private UUID user() {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO app_user (id, email, password_hash, display_name) VALUES (?, ?, 'x', 'U')",
        id,
        "user-" + id + "@example.test");
    return id;
  }

  private MvcTestResult get(String uri, UUID user) {
    return mvc.get().uri(uri).header(HttpHeaders.AUTHORIZATION, bearer(user)).exchange();
  }

  private MvcTestResult delete(String uri, UUID user) {
    return mvc.delete().uri(uri).header(HttpHeaders.AUTHORIZATION, bearer(user)).exchange();
  }

  private MvcTestResult post(String uri, UUID user, Map<String, String> body) {
    return mvc.post()
        .uri(uri)
        .header(HttpHeaders.AUTHORIZATION, bearer(user))
        .contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(body))
        .exchange();
  }

  private MvcTestResult patch(String uri, UUID user, Map<String, String> body) {
    return mvc.patch()
        .uri(uri)
        .header(HttpHeaders.AUTHORIZATION, bearer(user))
        .contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(body))
        .exchange();
  }

  private String bearer(UUID user) {
    return "Bearer " + tokens.issue(user);
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> body(MvcTestResult result) {
    return json.readValue(result.getResponse().getContentAsByteArray(), Map.class);
  }
}
