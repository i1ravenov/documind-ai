package ai.documind.tenant.application;

import ai.documind.common.error.DocumindException;
import ai.documind.common.error.ErrorCode;
import ai.documind.common.error.NotFoundException;
import ai.documind.common.tenant.TenantContext;
import ai.documind.core.persistence.TenantSessions;
import ai.documind.tenant.domain.Membership;
import ai.documind.tenant.domain.Tenant;
import ai.documind.tenant.infrastructure.MembershipRepository;
import ai.documind.tenant.infrastructure.TenantRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Membership check for tenant-scoped operations: binds the tenant to the current transaction (RLS)
 * and loads the caller's membership. Non-members get 404, so tenant IDs cannot be probed.
 *
 * <p>The API's {@code TenantAccessFilter} already admits only members (cached, DM-007); services
 * still call this as defense in depth: it reads the membership from the database inside the
 * operation's own transaction, so a cached decision can never outlive a removal here.
 */
@Component
public class TenantAccess {

  /** The caller's membership in the tenant, plus the tenant itself. */
  public record Access(Tenant tenant, Membership membership) {
    public UUID userId() {
      return membership.userId();
    }
  }

  private final TenantSessions sessions;
  private final TenantRepository tenants;
  private final MembershipRepository memberships;

  TenantAccess(
      TenantSessions sessions, TenantRepository tenants, MembershipRepository memberships) {
    this.sessions = sessions;
    this.tenants = tenants;
    this.memberships = memberships;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public Access require(UUID tenantId) {
    return check(tenantId, false);
  }

  /**
   * Like {@link #require}, but first locks the tenant row, so concurrent membership changes in the
   * same tenant run one after another and each sees the other's result (last-OWNER invariant).
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public Access requireLocked(UUID tenantId) {
    return check(tenantId, true);
  }

  static UUID currentUserId() {
    return TenantContext.current()
        .map(TenantContext::userId)
        .orElseThrow(() -> new IllegalStateException("No authenticated user in context"));
  }

  static DocumindException forbidden() {
    return new DocumindException(
        ErrorCode.ACCESS_DENIED, "Your role in this tenant does not allow this action.");
  }

  private Access check(UUID tenantId, boolean lock) {
    UUID userId = currentUserId();
    // The tenant comes from the URL path only (TenantAccessFilter). A different one here means a
    // caller passed a tenant ID from elsewhere, e.g. a request body: refuse instead of following
    // it.
    TenantContext.current()
        .map(TenantContext::tenantId)
        .filter(bound -> !bound.equals(tenantId))
        .ifPresent(
            bound -> {
              throw new IllegalStateException(
                  "Tenant " + tenantId + " requested while request is bound to " + bound);
            });
    sessions.bind(TenantContext.member(tenantId, userId));
    var tenant =
        (lock ? tenants.findForUpdateById(tenantId) : tenants.findById(tenantId))
            .filter(Tenant::isActive)
            .orElseThrow(() -> new NotFoundException("Tenant"));
    var membership =
        memberships
            .findById(new Membership.Id(tenantId, userId))
            .orElseThrow(() -> new NotFoundException("Tenant"));
    return new Access(tenant, membership);
  }
}
