package ai.documind.tenant.application;

import ai.documind.tenant.domain.TenantRole;
import java.time.Instant;
import java.util.UUID;

/** Immutable results of the tenant use cases; JSON shapes match docs/api/openapi.yaml. */
public final class TenantViews {

  private TenantViews() {}

  public record TenantView(
      UUID id, String name, String slug, TenantRole myRole, Instant createdAt) {}

  public record MemberView(
      UUID userId, String email, String displayName, TenantRole role, Instant joinedAt) {}

  public record InvitationView(
      UUID id, String email, TenantRole role, String status, Instant expiresAt) {}

  /**
   * Returned once, when the invitation is created. Until email delivery exists (PRD Q1) the inviter
   * passes the token on; it is never logged or shown again.
   */
  public record CreatedInvitation(
      UUID id,
      String email,
      TenantRole role,
      String status,
      Instant expiresAt,
      String acceptToken) {
    @Override
    public String toString() {
      return "CreatedInvitation[id=" + id + ", email=" + email + ", role=" + role + "]";
    }
  }
}
