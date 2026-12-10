package ai.documind.common.audit;

/** Audit action names. Stored as text and used as a filter in the API: never rename one. */
public final class AuditActions {

  private AuditActions() {}

  // Global (no tenant)
  public static final String USER_REGISTERED = "USER_REGISTERED";
  public static final String LOGIN_SUCCEEDED = "LOGIN_SUCCEEDED";
  public static final String LOGIN_FAILED = "LOGIN_FAILED";
  public static final String ACCOUNT_LOCKED = "ACCOUNT_LOCKED";
  public static final String SESSION_REUSE_DETECTED = "SESSION_REUSE_DETECTED";
  public static final String LOGOUT = "LOGOUT";

  // Tenant
  public static final String TENANT_CREATED = "TENANT_CREATED";
  public static final String TENANT_RENAMED = "TENANT_RENAMED";
  public static final String MEMBER_ROLE_CHANGED = "MEMBER_ROLE_CHANGED";
  public static final String MEMBER_REMOVED = "MEMBER_REMOVED";
  public static final String MEMBER_LEFT = "MEMBER_LEFT";
  public static final String INVITATION_CREATED = "INVITATION_CREATED";
  public static final String INVITATION_ACCEPTED = "INVITATION_ACCEPTED";
}
