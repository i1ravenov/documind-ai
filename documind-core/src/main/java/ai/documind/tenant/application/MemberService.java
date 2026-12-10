package ai.documind.tenant.application;

import ai.documind.auth.application.UserDirectory;
import ai.documind.auth.application.UserDirectory.UserSummary;
import ai.documind.common.audit.AuditActions;
import ai.documind.common.audit.AuditEvent;
import ai.documind.common.error.DocumindException;
import ai.documind.common.error.ErrorCode;
import ai.documind.common.error.NotFoundException;
import ai.documind.tenant.application.TenantViews.MemberView;
import ai.documind.tenant.domain.Membership;
import ai.documind.tenant.domain.TenantRole;
import ai.documind.tenant.infrastructure.MembershipRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Listing members, changing roles, removing members. Every change keeps at least one OWNER; changes
 * in one tenant are serialized by a lock on the tenant row, so two owners demoting each other at
 * the same time cannot leave the tenant ownerless.
 */
@Service
public class MemberService {

  private final MembershipRepository memberships;
  private final TenantAccess access;
  private final UserDirectory users;
  private final MembershipLookup lookup;
  private final ApplicationEventPublisher events;

  MemberService(
      MembershipRepository memberships,
      TenantAccess access,
      UserDirectory users,
      MembershipLookup lookup,
      ApplicationEventPublisher events) {
    this.events = events;
    this.memberships = memberships;
    this.access = access;
    this.users = users;
    this.lookup = lookup;
  }

  @Transactional(readOnly = true)
  public List<MemberView> list(UUID tenantId) {
    access.require(tenantId);
    var members = memberships.findByIdTenantIdOrderByJoinedAt(tenantId);
    var profiles = users.findByIds(members.stream().map(Membership::userId).toList());
    return members.stream().map(m -> view(m, profiles.get(m.userId()))).toList();
  }

  @Transactional
  public MemberView changeRole(UUID tenantId, UUID userId, TenantRole newRole) {
    var actor = access.requireLocked(tenantId).membership();
    var target = target(tenantId, userId);
    if (!actor.role().canChangeRole(target.role(), newRole)) {
      throw TenantAccess.forbidden();
    }
    if (target.role() == TenantRole.OWNER && newRole != TenantRole.OWNER) {
      ensureAnotherOwner(tenantId);
    }
    TenantRole previous = target.role();
    target.changeRole(newRole);
    events.publishEvent(
        AuditEvent.inTenant(
            AuditActions.MEMBER_ROLE_CHANGED,
            tenantId,
            actor.userId(),
            "USER",
            userId,
            Map.of("from", previous.name(), "to", newRole.name())));
    lookup.evictAfterCommit(tenantId, userId);
    return view(target, users.findById(userId).orElse(null));
  }

  /** Removes a member; any member may remove themselves (leave the tenant). */
  @Transactional
  public void remove(UUID tenantId, UUID userId) {
    var actor = access.requireLocked(tenantId).membership();
    var target = target(tenantId, userId);
    boolean leaving = actor.userId().equals(userId);
    if (!leaving && !actor.role().canRemove(target.role())) {
      throw TenantAccess.forbidden();
    }
    if (target.role() == TenantRole.OWNER) {
      ensureAnotherOwner(tenantId);
    }
    memberships.delete(target);
    events.publishEvent(
        AuditEvent.inTenant(
            leaving ? AuditActions.MEMBER_LEFT : AuditActions.MEMBER_REMOVED,
            tenantId,
            actor.userId(),
            "USER",
            userId,
            Map.of("role", target.role().name())));
    lookup.evictAfterCommit(tenantId, userId);
  }

  private Membership target(UUID tenantId, UUID userId) {
    return memberships
        .findById(new Membership.Id(tenantId, userId))
        .orElseThrow(() -> new NotFoundException("Member"));
  }

  private void ensureAnotherOwner(UUID tenantId) {
    if (memberships.countByIdTenantIdAndRole(tenantId, TenantRole.OWNER) <= 1) {
      throw new DocumindException(
          ErrorCode.CONFLICT,
          "A tenant must keep at least one OWNER. Make someone else OWNER first.");
    }
  }

  private static MemberView view(Membership m, UserSummary user) {
    return new MemberView(
        m.userId(),
        user == null ? null : user.email(),
        user == null ? null : user.displayName(),
        m.role(),
        m.joinedAt());
  }
}
