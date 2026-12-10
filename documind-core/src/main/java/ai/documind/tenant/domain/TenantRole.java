package ai.documind.tenant.domain;

/**
 * Roles within a tenant and the membership-management rules of the PRD §6 role matrix.
 *
 * <p>Interpretation of "ADMIN: invite / remove members, change roles — MEMBER only": an ADMIN may
 * act only on MEMBERs and may grant only the MEMBER role. Anything that grants ADMIN or OWNER, or
 * touches an ADMIN or OWNER, needs an OWNER, so no one can raise privileges above their own
 * management rights.
 */
public enum TenantRole {
  OWNER,
  ADMIN,
  MEMBER;

  public boolean canManageTenantSettings() {
    return this == OWNER;
  }

  public boolean canViewAuditLog() {
    return this == OWNER || this == ADMIN;
  }

  /** Viewing invitations and inviting at all. */
  public boolean canManageMembers() {
    return this == OWNER || this == ADMIN;
  }

  public boolean canInviteAs(TenantRole invitedRole) {
    return switch (this) {
      case OWNER ->
          invitedRole != OWNER; // ownership is granted by a role change, not by invitation
      case ADMIN -> invitedRole == MEMBER;
      case MEMBER -> false;
    };
  }

  public boolean canChangeRole(TenantRole targetCurrentRole, TenantRole newRole) {
    return switch (this) {
      case OWNER -> true;
      case ADMIN -> targetCurrentRole == MEMBER && newRole == MEMBER;
      case MEMBER -> false;
    };
  }

  /**
   * Removing someone else. Leaving (removing yourself) is always allowed, subject to last-owner.
   */
  public boolean canRemove(TenantRole targetRole) {
    return switch (this) {
      case OWNER -> true;
      case ADMIN -> targetRole == MEMBER;
      case MEMBER -> false;
    };
  }
}
