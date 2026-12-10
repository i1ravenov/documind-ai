package ai.documind.auth.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * A person who can sign in ({@code app_user}). Global, not tenant-scoped: membership in tenants is
 * a separate relation. Owned by the auth module until a user-profile module needs it.
 */
@Entity
@Table(name = "app_user")
public class UserAccount {

  @Id private UUID id;

  @Column(columnDefinition = "citext", nullable = false, unique = true)
  private String email;

  @Column(nullable = false)
  private String passwordHash;

  @Column(nullable = false)
  private String displayName;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private UserStatus status;

  private int failedLogins;
  private Instant lockedUntil;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  @Column(nullable = false)
  private Instant updatedAt;

  protected UserAccount() {}

  public static UserAccount register(
      UUID id, String email, String passwordHash, String displayName, Instant now) {
    var user = new UserAccount();
    user.id = id;
    user.email = email;
    user.passwordHash = passwordHash;
    user.displayName = displayName;
    user.status = UserStatus.ACTIVE;
    user.createdAt = now;
    user.updatedAt = now;
    return user;
  }

  /** Whether a login may even be attempted (password not checked). */
  public boolean canSignInAt(Instant now) {
    return status == UserStatus.ACTIVE && (lockedUntil == null || !now.isBefore(lockedUntil));
  }

  /**
   * Counts a wrong password. Every {@code maxAttempts}-th consecutive failure locks the account,
   * each time for twice as long (base, 2×base, 4×base … capped at {@code maxDuration}).
   */
  public void recordFailedLogin(
      Instant now, int maxAttempts, Duration baseDuration, Duration maxDuration) {
    failedLogins++;
    if (failedLogins % maxAttempts == 0) {
      int lockouts = failedLogins / maxAttempts;
      Duration duration = baseDuration.multipliedBy(1L << Math.min(lockouts - 1, 20));
      lockedUntil = now.plus(duration.compareTo(maxDuration) > 0 ? maxDuration : duration);
    }
    updatedAt = now;
  }

  public void recordSuccessfulLogin(Instant now) {
    if (failedLogins != 0 || lockedUntil != null) {
      failedLogins = 0;
      lockedUntil = null;
      updatedAt = now;
    }
  }

  public UUID id() {
    return id;
  }

  public String email() {
    return email;
  }

  public String passwordHash() {
    return passwordHash;
  }

  public String displayName() {
    return displayName;
  }

  public UserStatus status() {
    return status;
  }

  public int failedLogins() {
    return failedLogins;
  }

  public Instant lockedUntil() {
    return lockedUntil;
  }
}
