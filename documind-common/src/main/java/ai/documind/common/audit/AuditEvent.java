package ai.documind.common.audit;

import java.util.Map;
import java.util.UUID;

/**
 * Something worth an audit-log entry (threat model R1). Modules publish it as a Spring application
 * event inside their transaction; the audit module writes it in that same transaction, so the entry
 * exists exactly when the change does. Publishers state tenant and actor explicitly.
 *
 * <p>{@code details} must never contain secrets (passwords, tokens) or document content.
 *
 * @param tenantId {@code null} for global events (registration, sign-in)
 * @param actorId who did it; {@code null} if unknown (e.g. sign-in attempt for an unknown email)
 */
public record AuditEvent(
    String action,
    UUID tenantId,
    UUID actorId,
    String targetType,
    UUID targetId,
    Map<String, Object> details) {

  public AuditEvent {
    if (action == null || action.isBlank()) {
      throw new IllegalArgumentException("action is required");
    }
    details = details == null ? Map.of() : Map.copyOf(details);
  }

  public static AuditEvent global(
      String action, UUID actorId, String targetType, UUID targetId, Map<String, Object> details) {
    return new AuditEvent(action, null, actorId, targetType, targetId, details);
  }

  public static AuditEvent inTenant(
      String action,
      UUID tenantId,
      UUID actorId,
      String targetType,
      UUID targetId,
      Map<String, Object> details) {
    if (tenantId == null) {
      throw new IllegalArgumentException("tenantId is required for tenant events");
    }
    return new AuditEvent(action, tenantId, actorId, targetType, targetId, details);
  }
}
