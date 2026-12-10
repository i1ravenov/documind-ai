package ai.documind.auth.domain;

/** Account state. Temporary lockout after failed logins is {@code lockedUntil}, not a status. */
public enum UserStatus {
  ACTIVE,
  /** Locked by an administrator until unlocked. */
  LOCKED,
  DISABLED
}
