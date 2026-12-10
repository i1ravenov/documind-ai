package ai.documind.tenant.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A user's role in a tenant ({@code tenant_membership}). */
@Entity
@Table(name = "tenant_membership")
public class Membership {

  @Embeddable
  public record Id(
      @Column(name = "tenant_id", nullable = false) UUID tenantId,
      @Column(name = "user_id", nullable = false) UUID userId) {}

  @EmbeddedId private Id id;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private TenantRole role;

  @Column(nullable = false, updatable = false)
  private Instant joinedAt;

  protected Membership() {}

  public static Membership join(UUID tenantId, UUID userId, TenantRole role, Instant now) {
    var membership = new Membership();
    membership.id = new Id(tenantId, userId);
    membership.role = role;
    membership.joinedAt = now;
    return membership;
  }

  public void changeRole(TenantRole newRole) {
    this.role = newRole;
  }

  public UUID tenantId() {
    return id.tenantId();
  }

  public UUID userId() {
    return id.userId();
  }

  public TenantRole role() {
    return role;
  }

  public Instant joinedAt() {
    return joinedAt;
  }
}
