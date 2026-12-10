package ai.documind.tenant.application;

import ai.documind.auth.application.UserDirectory;
import ai.documind.auth.infrastructure.OpaqueTokens;
import ai.documind.common.audit.AuditActions;
import ai.documind.common.audit.AuditEvent;
import ai.documind.common.error.DocumindException;
import ai.documind.common.error.ErrorCode;
import ai.documind.common.error.NotFoundException;
import ai.documind.common.id.UuidV7Generator;
import ai.documind.common.tenant.TenantContext;
import ai.documind.core.persistence.TenantSessions;
import ai.documind.tenant.application.TenantViews.CreatedInvitation;
import ai.documind.tenant.application.TenantViews.InvitationView;
import ai.documind.tenant.application.TenantViews.MemberView;
import ai.documind.tenant.domain.Invitation;
import ai.documind.tenant.domain.Membership;
import ai.documind.tenant.domain.TenantRole;
import ai.documind.tenant.infrastructure.InvitationRepository;
import ai.documind.tenant.infrastructure.MembershipRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Invitations by email. The accept token is {@code <tenantId>.<secret>}: the invitee is not a
 * member yet, so the tenant part tells the database which tenant's invitations to look in
 * (row-level security), and the secret proves possession. A forged tenant ID finds nothing.
 */
@Service
public class InvitationService {

  static final Duration VALIDITY = Duration.ofDays(7);

  private final InvitationRepository invitations;
  private final MembershipRepository memberships;
  private final TenantAccess access;
  private final TenantSessions sessions;
  private final UserDirectory users;
  private final UuidV7Generator ids;
  private final Clock clock;
  private final ApplicationEventPublisher events;

  InvitationService(
      InvitationRepository invitations,
      MembershipRepository memberships,
      TenantAccess access,
      TenantSessions sessions,
      UserDirectory users,
      UuidV7Generator ids,
      Clock clock,
      ApplicationEventPublisher events) {
    this.events = events;
    this.invitations = invitations;
    this.memberships = memberships;
    this.access = access;
    this.sessions = sessions;
    this.users = users;
    this.ids = ids;
    this.clock = clock;
  }

  @Transactional
  public CreatedInvitation invite(UUID tenantId, String rawEmail, TenantRole role) {
    var actor = access.require(tenantId).membership();
    if (!actor.role().canInviteAs(role)) {
      throw TenantAccess.forbidden();
    }
    String email = rawEmail.strip().toLowerCase(Locale.ROOT);
    Instant now = clock.instant();

    var existingUser = users.findByEmail(email);
    if (existingUser.isPresent()
        && memberships.existsById(new Membership.Id(tenantId, existingUser.get().id()))) {
      throw new DocumindException(ErrorCode.CONFLICT, "This person is already a member.");
    }
    var pending =
        invitations.findByTenantIdAndEmailAndStatus(tenantId, email, Invitation.Status.PENDING);
    if (pending.isPresent()) {
      if (pending.get().isOpenAt(now)) {
        throw new DocumindException(
            ErrorCode.CONFLICT, "An invitation for this email address is already pending.");
      }
      pending.get().markExpired();
      invitations.flush(); // frees the "one pending invitation per email" unique index
    }

    String token = tenantId + "." + OpaqueTokens.generate();
    var invitation =
        Invitation.create(
            ids.next(),
            tenantId,
            email,
            role,
            OpaqueTokens.hash(token),
            actor.userId(),
            now,
            now.plus(VALIDITY));
    invitations.save(invitation);
    events.publishEvent(
        AuditEvent.inTenant(
            AuditActions.INVITATION_CREATED,
            tenantId,
            actor.userId(),
            "INVITATION",
            invitation.id(),
            Map.of("email", email, "role", role.name())));
    return new CreatedInvitation(
        invitation.id(),
        invitation.email(),
        invitation.role(),
        invitation.status().name(),
        invitation.expiresAt(),
        token);
  }

  @Transactional(readOnly = true)
  public List<InvitationView> listPending(UUID tenantId) {
    var actor = access.require(tenantId).membership();
    if (!actor.role().canManageMembers()) {
      throw TenantAccess.forbidden();
    }
    Instant now = clock.instant();
    return invitations
        .findByTenantIdAndStatusOrderByCreatedAt(tenantId, Invitation.Status.PENDING)
        .stream()
        .filter(i -> i.isOpenAt(now))
        .map(i -> new InvitationView(i.id(), i.email(), i.role(), i.status().name(), i.expiresAt()))
        .toList();
  }

  /** Joins the tenant if the signed-in user's email matches the invitation. Idempotent. */
  @Transactional
  public MemberView accept(String token) {
    UUID userId = TenantAccess.currentUserId();
    UUID tenantId = tenantOf(token);
    // Possession of the token authorizes looking into this tenant's invitations; RLS limits the
    // lookup to that tenant.
    sessions.bind(TenantContext.member(tenantId, userId));
    var invitation =
        invitations
            .findForUpdateByTokenHash(OpaqueTokens.hash(token))
            .orElseThrow(() -> new NotFoundException("Invitation"));
    var user = users.findById(userId).orElseThrow(() -> new NotFoundException("Invitation"));
    if (!invitation.email().equalsIgnoreCase(user.email())) {
      throw new DocumindException(
          ErrorCode.ACCESS_DENIED,
          "This invitation was sent to a different email address. Sign in with that address.");
    }
    var existing = memberships.findById(new Membership.Id(tenantId, userId));
    if (invitation.status() == Invitation.Status.ACCEPTED && existing.isPresent()) {
      return view(existing.get(), user);
    }
    if (!invitation.isOpenAt(clock.instant())) {
      throw new DocumindException(ErrorCode.GONE, "This invitation has expired or was revoked.");
    }
    invitation.accept();
    var membership =
        existing.orElseGet(
            () ->
                memberships.save(
                    Membership.join(tenantId, userId, invitation.role(), clock.instant())));
    events.publishEvent(
        AuditEvent.inTenant(
            AuditActions.INVITATION_ACCEPTED,
            tenantId,
            userId,
            "INVITATION",
            invitation.id(),
            Map.of("role", membership.role().name())));
    return view(membership, user);
  }

  private static UUID tenantOf(String token) {
    int dot = token.indexOf('.');
    try {
      return UUID.fromString(token.substring(0, Math.max(dot, 0)));
    } catch (IllegalArgumentException e) {
      throw new NotFoundException("Invitation");
    }
  }

  private static MemberView view(Membership m, UserDirectory.UserSummary user) {
    return new MemberView(m.userId(), user.email(), user.displayName(), m.role(), m.joinedAt());
  }
}
