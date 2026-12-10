package ai.documind.tenant.application;

import ai.documind.common.error.DocumindException;
import ai.documind.common.error.ErrorCode;
import ai.documind.common.id.UuidV7Generator;
import ai.documind.common.tenant.TenantContext;
import ai.documind.core.persistence.TenantSessions;
import ai.documind.tenant.application.TenantViews.TenantView;
import ai.documind.tenant.domain.Membership;
import ai.documind.tenant.domain.Tenant;
import ai.documind.tenant.domain.TenantRole;
import ai.documind.tenant.infrastructure.MembershipRepository;
import ai.documind.tenant.infrastructure.TenantRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TenantService {

  private final TenantRepository tenants;
  private final MembershipRepository memberships;
  private final TenantAccess access;
  private final TenantSessions sessions;
  private final UuidV7Generator ids;
  private final Clock clock;

  TenantService(
      TenantRepository tenants,
      MembershipRepository memberships,
      TenantAccess access,
      TenantSessions sessions,
      UuidV7Generator ids,
      Clock clock) {
    this.tenants = tenants;
    this.memberships = memberships;
    this.access = access;
    this.sessions = sessions;
    this.ids = ids;
    this.clock = clock;
  }

  /** Creates a tenant with the caller as its OWNER. */
  @Transactional
  public TenantView create(String name, String slug) {
    UUID userId = TenantAccess.currentUserId();
    UUID tenantId = ids.next();
    Instant now = clock.instant();
    // RLS: the tenant row needs created_by = current user, the membership needs the new tenant.
    sessions.bind(TenantContext.member(tenantId, userId));
    var tenant = Tenant.create(tenantId, name.strip(), slug, userId, now);
    try {
      tenants.saveAndFlush(tenant);
    } catch (DataIntegrityViolationException e) {
      if (String.valueOf(e.getMostSpecificCause().getMessage()).contains("tenant_slug_key")) {
        throw new DocumindException(ErrorCode.CONFLICT, "This tenant slug is already taken.");
      }
      throw e;
    }
    memberships.save(Membership.join(tenantId, userId, TenantRole.OWNER, now));
    return view(tenant, TenantRole.OWNER);
  }

  @Transactional(readOnly = true)
  public TenantView get(UUID tenantId) {
    var access = this.access.require(tenantId);
    return view(access.tenant(), access.membership().role());
  }

  @Transactional
  public TenantView rename(UUID tenantId, String name) {
    var access = this.access.require(tenantId);
    if (!access.membership().role().canManageTenantSettings()) {
      throw TenantAccess.forbidden();
    }
    access.tenant().rename(name.strip());
    return view(access.tenant(), access.membership().role());
  }

  private static TenantView view(Tenant tenant, TenantRole myRole) {
    return new TenantView(tenant.id(), tenant.name(), tenant.slug(), myRole, tenant.createdAt());
  }
}
