package ai.documind.auth.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.net.InetAddress;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One refresh token of a sign-in session ({@code refresh_token}). Only the SHA-256 hash of the
 * opaque token is stored. All tokens rotated from the same sign-in share a {@code familyId}; using
 * a token that was already rotated means it was copied, so the whole family is revoked (ADR-0006).
 */
@Entity
@Table(name = "refresh_token")
public class RefreshToken {

  @Id private UUID id;

  @Column(nullable = false, updatable = false)
  private UUID userId;

  @Column(nullable = false, updatable = false, unique = true)
  private byte[] tokenHash;

  @Column(nullable = false, updatable = false)
  private UUID familyId;

  @Column(nullable = false, updatable = false)
  private Instant expiresAt;

  private Instant revokedAt;
  private UUID replacedBy;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  @Column(updatable = false)
  private String userAgent;

  @JdbcTypeCode(SqlTypes.INET)
  @Column(columnDefinition = "inet", updatable = false)
  private InetAddress ip;

  protected RefreshToken() {}

  public static RefreshToken issue(
      UUID id,
      UUID userId,
      byte[] tokenHash,
      UUID familyId,
      Instant now,
      Instant expiresAt,
      String userAgent,
      InetAddress ip) {
    var token = new RefreshToken();
    token.id = id;
    token.userId = userId;
    token.tokenHash = tokenHash.clone();
    token.familyId = familyId;
    token.createdAt = now;
    token.expiresAt = expiresAt;
    token.userAgent = userAgent;
    token.ip = ip;
    return token;
  }

  /** Revoked or already exchanged for a newer token. */
  public boolean isUsed() {
    return revokedAt != null || replacedBy != null;
  }

  public boolean isExpiredAt(Instant now) {
    return !now.isBefore(expiresAt);
  }

  public void rotateTo(UUID successorId, Instant now) {
    replacedBy = successorId;
    revokedAt = now;
  }

  public UUID id() {
    return id;
  }

  public UUID userId() {
    return userId;
  }

  public UUID familyId() {
    return familyId;
  }

  public Instant expiresAt() {
    return expiresAt;
  }
}
