package ai.documind.tenant.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * An invitation to join a tenant ({@code tenant_invitation}). The accept token is a bearer secret:
 * only its SHA-256 is stored.
 */
@Entity
@Table(name = "tenant_invitation")
public class Invitation {

  public enum Status {
    PENDING,
    ACCEPTED,
    REVOKED,
    EXPIRED
  }

  @Id private UUID id;

  @Column(nullable = false, updatable = false)
  private UUID tenantId;

  @Column(columnDefinition = "citext", nullable = false, updatable = false)
  private String email;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private TenantRole role;

  @Column(nullable = false, updatable = false, unique = true)
  private byte[] tokenHash;

  @Column(nullable = false, updatable = false)
  private UUID invitedBy;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private Status status;

  @Column(nullable = false, updatable = false)
  private Instant expiresAt;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  protected Invitation() {}

  public static Invitation create(
      UUID id,
      UUID tenantId,
      String email,
      TenantRole role,
      byte[] tokenHash,
      UUID invitedBy,
      Instant now,
      Instant expiresAt) {
    if (role == TenantRole.OWNER) {
      throw new IllegalArgumentException("Ownership cannot be granted by invitation");
    }
    var invitation = new Invitation();
    invitation.id = id;
    invitation.tenantId = tenantId;
    invitation.email = email;
    invitation.role = role;
    invitation.tokenHash = tokenHash.clone();
    invitation.invitedBy = invitedBy;
    invitation.status = Status.PENDING;
    invitation.createdAt = now;
    invitation.expiresAt = expiresAt;
    return invitation;
  }

  /** Pending and not yet expired. */
  public boolean isOpenAt(Instant now) {
    return status == Status.PENDING && now.isBefore(expiresAt);
  }

  public void markExpired() {
    status = Status.EXPIRED;
  }

  public void accept() {
    status = Status.ACCEPTED;
  }

  public UUID id() {
    return id;
  }

  public UUID tenantId() {
    return tenantId;
  }

  public String email() {
    return email;
  }

  public TenantRole role() {
    return role;
  }

  public Status status() {
    return status;
  }

  public Instant expiresAt() {
    return expiresAt;
  }
}
