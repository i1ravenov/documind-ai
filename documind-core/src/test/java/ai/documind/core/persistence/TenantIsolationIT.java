package ai.documind.core.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.documind.common.tenant.TenantContext;
import ai.documind.support.PostgresTestcontainersConfiguration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * DM-003: PostgreSQL row-level security plus {@link TenantAwareJpaTransactionManager} isolate
 * tenants even when application code forgets a {@code WHERE tenant_id = ?}. All queries below are
 * deliberately unfiltered and run as the application role.
 */
@SpringBootTest(
    classes = TenantIsolationIT.TestApp.class,
    // One pooled connection: every transaction reuses the same physical connection.
    properties = "spring.datasource.hikari.maximum-pool-size=1")
@Import(PostgresTestcontainersConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TenantIsolationIT {

  @SpringBootConfiguration
  @EnableAutoConfiguration
  @Import(PersistenceConfig.class)
  static class TestApp {}

  private static final UUID USER_A = UUID.randomUUID();
  private static final UUID USER_B = UUID.randomUUID();
  private static final UUID TENANT_A = UUID.randomUUID();
  private static final UUID TENANT_B = UUID.randomUUID();

  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired PostgreSQLContainer postgres;

  private TransactionTemplate tx;

  @BeforeAll
  void seedAsSchemaOwner() {
    tx = new TransactionTemplate(transactionManager);
    var owner =
        new JdbcTemplate(
            new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
    for (var t : List.of(new UUID[] {TENANT_A, USER_A}, new UUID[] {TENANT_B, USER_B})) {
      UUID tenant = t[0];
      UUID user = t[1];
      owner.update(
          "INSERT INTO app_user (id, email, password_hash, display_name) VALUES (?, ?, 'x', 'User')",
          user,
          user + "@example.test");
      owner.update(
          "INSERT INTO tenant (id, name, slug, created_by) VALUES (?, 'Tenant', ?, ?)",
          tenant,
          "t-" + tenant.toString().substring(0, 8),
          user);
      owner.update(
          "INSERT INTO tenant_membership (tenant_id, user_id, role) VALUES (?, ?, 'OWNER')",
          tenant,
          user);
      owner.update(
          """
          INSERT INTO tenant_invitation (id, tenant_id, email, role, token_hash, invited_by, expires_at)
          VALUES (?, ?, 'invitee@example.test', 'MEMBER', ?, ?, now() + interval '1 day')""",
          UUID.randomUUID(),
          tenant,
          tenant.toString().getBytes(),
          user);
      owner.update(
          "INSERT INTO audit_event (id, tenant_id, actor_id, action) VALUES (?, ?, ?, 'TENANT_CREATED')",
          UUID.randomUUID(),
          tenant,
          user);
    }
    owner.update(
        "INSERT INTO audit_event (id, tenant_id, actor_id, action) VALUES (?, NULL, ?, 'USER_LOGGED_IN')",
        UUID.randomUUID(),
        USER_A);
  }

  @Test
  void usesTenantAwareTransactionManager() {
    assertThat(transactionManager).isInstanceOf(TenantAwareJpaTransactionManager.class);
  }

  @Test
  void applicationRoleCannotBypassRowLevelSecurity() {
    Map<String, Object> role =
        jdbc.queryForMap(
            "SELECT current_user AS name, rolsuper, rolbypassrls FROM pg_roles WHERE rolname = current_user");
    assertThat(role)
        .containsEntry("name", "documind_app")
        .containsEntry("rolsuper", false)
        .containsEntry("rolbypassrls", false);
  }

  @Test
  void withoutContextNoTenantRowsAreVisible() {
    Function<JdbcTemplate, List<Long>> countAll =
        j ->
            List.of(
                count(j, "tenant"),
                count(j, "tenant_membership"),
                count(j, "tenant_invitation"),
                count(j, "audit_event"));

    assertThat(inTransaction(null, countAll)).containsOnly(0L);
    // Outside any transaction (auto-commit) as well.
    assertThat(countAll.apply(jdbc)).containsOnly(0L);
  }

  @Test
  void tenantContextSeesOnlyItsOwnRows() {
    var ctx = TenantContext.member(TENANT_A, USER_A);
    assertThat(visibleIds(ctx, "SELECT id FROM tenant")).containsExactly(TENANT_A);
    assertThat(visibleIds(ctx, "SELECT tenant_id FROM tenant_invitation"))
        .containsExactly(TENANT_A);
    assertThat(visibleIds(ctx, "SELECT tenant_id FROM tenant_membership"))
        .containsExactly(TENANT_A);
    // Global (NULL-tenant) audit events and tenant B's events stay hidden.
    assertThat(visibleIds(ctx, "SELECT tenant_id FROM audit_event")).containsExactly(TENANT_A);

    var ctxB = TenantContext.member(TENANT_B, USER_B);
    assertThat(visibleIds(ctxB, "SELECT tenant_id FROM tenant_invitation"))
        .containsExactly(TENANT_B);
  }

  @Test
  void userContextListsOnlyTheUsersOwnTenants() {
    var ctx = TenantContext.user(USER_B);
    assertThat(visibleIds(ctx, "SELECT id FROM tenant")).containsExactly(TENANT_B);
    assertThat(visibleIds(ctx, "SELECT tenant_id FROM tenant_membership"))
        .containsExactly(TENANT_B);
    assertThat(visibleCount(ctx, "tenant_invitation")).isZero();
  }

  @Test
  void cannotWriteIntoAnotherTenant() {
    var ctx = TenantContext.member(TENANT_A, USER_A);

    assertThatThrownBy(
            () ->
                inTransaction(
                    ctx,
                    j ->
                        j.update(
                            """
                            INSERT INTO tenant_invitation
                              (id, tenant_id, email, role, token_hash, invited_by, expires_at)
                            VALUES (?, ?, 'x@example.test', 'MEMBER', ?, ?, now())""",
                            UUID.randomUUID(),
                            TENANT_B,
                            UUID.randomUUID().toString().getBytes(),
                            USER_A)))
        .hasStackTraceContaining("violates row-level security policy");

    // A user cannot add themselves to a tenant they are not acting in.
    assertThatThrownBy(
            () ->
                inTransaction(
                    TenantContext.user(USER_A),
                    j ->
                        j.update(
                            "INSERT INTO tenant_membership (tenant_id, user_id, role) VALUES (?, ?, 'OWNER')",
                            TENANT_B,
                            USER_A)))
        .hasStackTraceContaining("violates row-level security policy");

    // Updates and deletes of another tenant's rows silently match nothing.
    assertThat(updateAs(ctx, "UPDATE tenant SET name = 'hijacked' WHERE id = ?", TENANT_B))
        .isZero();
    assertThat(updateAs(ctx, "DELETE FROM tenant_membership WHERE tenant_id = ?", TENANT_B))
        .isZero();
  }

  @Test
  void auditLogIsAppendOnlyForTheApplication() {
    var ctx = TenantContext.member(TENANT_A, USER_A);
    assertThatThrownBy(
            () -> inTransaction(ctx, j -> j.update("UPDATE audit_event SET action = 'TAMPERED'")))
        .hasStackTraceContaining("permission denied");
    assertThatThrownBy(() -> inTransaction(ctx, j -> j.update("DELETE FROM audit_event")))
        .hasStackTraceContaining("permission denied");
    // Global events (e.g. login) may be written without a tenant.
    assertThat(
            updateAs(
                TenantContext.user(USER_A),
                "INSERT INTO audit_event (id, actor_id, action) VALUES (?, ?, 'USER_LOGGED_IN')",
                UUID.randomUUID(),
                USER_A))
        .isOne();
  }

  @Test
  void contextDoesNotLeakToTheNextTransactionOnTheSamePooledConnection() {
    var ctx = TenantContext.member(TENANT_A, USER_A);
    Integer pidWithContext =
        inTransaction(
            ctx,
            j -> {
              assertThat(setting(j, "app.tenant_id")).isEqualTo(TENANT_A.toString());
              assertThat(setting(j, "app.user_id")).isEqualTo(USER_A.toString());
              return backendPid(j);
            });

    Integer pidAfterCommit =
        inTransaction(
            null,
            j -> {
              assertThat(setting(j, "app.tenant_id")).isNullOrEmpty();
              assertThat(setting(j, "app.user_id")).isNullOrEmpty();
              assertThat(count(j, "tenant_invitation")).isZero();
              return backendPid(j);
            });
    assertThat(pidAfterCommit).as("same physical connection").isEqualTo(pidWithContext);

    // Also after a rollback.
    assertThatThrownBy(
            () ->
                inTransaction(
                    ctx,
                    j -> {
                      throw new IllegalStateException("boom");
                    }))
        .isInstanceOf(IllegalStateException.class);
    assertThat(settingWithoutContext("app.tenant_id")).isNullOrEmpty();
    Integer pidAfterRollback = inTransaction(null, TenantIsolationIT::backendPid);
    assertThat(pidAfterRollback).isEqualTo(pidWithContext);
  }

  private List<UUID> visibleIds(TenantContext ctx, String sql) {
    return inTransaction(ctx, j -> ids(j, sql));
  }

  private long visibleCount(TenantContext ctx, String table) {
    return inTransaction(ctx, j -> count(j, table));
  }

  private int updateAs(TenantContext ctx, String sql, Object... args) {
    return inTransaction(ctx, j -> j.update(sql, args));
  }

  private String settingWithoutContext(String name) {
    return inTransaction(null, j -> setting(j, name));
  }

  private <T> T inTransaction(TenantContext ctx, Function<JdbcTemplate, T> work) {
    if (ctx == null) {
      return tx.execute(status -> work.apply(jdbc));
    }
    return ctx.call(() -> tx.execute(status -> work.apply(jdbc)));
  }

  private static long count(JdbcTemplate j, String table) {
    return j.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }

  private static List<UUID> ids(JdbcTemplate j, String sql) {
    return j.queryForList(sql, UUID.class);
  }

  private static String setting(JdbcTemplate j, String name) {
    return j.queryForObject("SELECT current_setting(?, true)", String.class, name);
  }

  private static Integer backendPid(JdbcTemplate j) {
    return j.queryForObject("SELECT pg_backend_pid()", Integer.class);
  }
}
