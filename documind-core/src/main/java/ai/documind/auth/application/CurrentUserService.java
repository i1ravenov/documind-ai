package ai.documind.auth.application;

import ai.documind.auth.application.AuthExceptions.InvalidSessionException;
import ai.documind.auth.application.AuthViews.CurrentUserView;
import ai.documind.auth.application.AuthViews.MembershipView;
import ai.documind.auth.infrastructure.UserAccountRepository;
import ai.documind.common.tenant.TenantContext;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CurrentUserService {

  private final UserAccountRepository users;
  private final JdbcClient jdbc;

  CurrentUserService(UserAccountRepository users, JdbcClient jdbc) {
    this.users = users;
    this.jdbc = jdbc;
  }

  /**
   * The signed-in user and their tenants. Runs in the user's {@link TenantContext}; row-level
   * security independently limits the rows to this user's memberships and tenants. Moves to the
   * tenant module's service in DM-006.
   */
  @Transactional(readOnly = true)
  public CurrentUserView currentUser() {
    UUID userId =
        TenantContext.current()
            .map(TenantContext::userId)
            .orElseThrow(() -> new IllegalStateException("No authenticated user in context"));
    var user = users.findById(userId).orElseThrow(InvalidSessionException::new);
    var memberships =
        jdbc.sql(
                """
                SELECT m.tenant_id, t.name, m.role
                FROM tenant_membership m JOIN tenant t ON t.id = m.tenant_id
                WHERE m.user_id = :userId AND t.status = 'ACTIVE'
                ORDER BY t.name""")
            .param("userId", userId)
            .query(
                (rs, n) ->
                    new MembershipView(
                        rs.getObject("tenant_id", UUID.class),
                        rs.getString("name"),
                        rs.getString("role")))
            .list();
    return new CurrentUserView(user.id(), user.email(), user.displayName(), memberships);
  }
}
