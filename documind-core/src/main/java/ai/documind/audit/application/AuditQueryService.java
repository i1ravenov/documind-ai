package ai.documind.audit.application;

import ai.documind.common.error.DocumindException;
import ai.documind.common.error.ErrorCode;
import ai.documind.common.error.ValidationException;
import ai.documind.tenant.application.TenantAccess;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reading a tenant's audit log (OWNER and ADMIN, PRD §6), newest first, paged by ID (UUIDv7 is
 * time-ordered). IP address and user agent are kept for investigations but not returned.
 */
@Service
public class AuditQueryService {

  public static final int MAX_LIMIT = 100;

  public record AuditEventView(
      UUID id,
      UUID actorId,
      String action,
      String targetType,
      UUID targetId,
      Map<String, Object> details,
      Instant createdAt) {}

  public record AuditPage(List<AuditEventView> items, String nextCursor) {}

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

  private final JdbcClient jdbc;
  private final TenantAccess access;

  AuditQueryService(JdbcClient jdbc, TenantAccess access) {
    this.jdbc = jdbc;
    this.access = access;
  }

  @Transactional(readOnly = true)
  public AuditPage list(UUID tenantId, String action, String cursor, int limit) {
    if (!access.require(tenantId).membership().role().canViewAuditLog()) {
      throw new DocumindException(
          ErrorCode.ACCESS_DENIED, "Only OWNERs and ADMINs can view the audit log.");
    }
    if (limit < 1 || limit > MAX_LIMIT) {
      throw new ValidationException("limit", "must be between 1 and " + MAX_LIMIT);
    }
    UUID after = parseCursor(cursor);

    var sql =
        new StringBuilder(
            "SELECT id, actor_id, action, target_type, target_id, details::text AS details,"
                + " created_at FROM audit_event WHERE tenant_id = :tenantId");
    var params = new java.util.HashMap<String, Object>();
    params.put("tenantId", tenantId);
    if (action != null && !action.isBlank()) {
      sql.append(" AND action = :action");
      params.put("action", action);
    }
    if (after != null) {
      sql.append(" AND id < :after");
      params.put("after", after);
    }
    sql.append(" ORDER BY id DESC LIMIT :limit");
    params.put("limit", limit + 1); // one extra row tells whether there is a next page

    List<AuditEventView> rows =
        jdbc.sql(sql.toString())
            .params(params)
            .query(
                (rs, n) ->
                    new AuditEventView(
                        rs.getObject("id", UUID.class),
                        rs.getObject("actor_id", UUID.class),
                        rs.getString("action"),
                        rs.getString("target_type"),
                        rs.getObject("target_id", UUID.class),
                        JSON.readValue(rs.getString("details"), MAP),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()))
            .list();
    if (rows.size() <= limit) {
      return new AuditPage(rows, null);
    }
    var page = rows.subList(0, limit);
    return new AuditPage(List.copyOf(page), page.getLast().id().toString());
  }

  private static UUID parseCursor(String cursor) {
    if (cursor == null || cursor.isBlank()) {
      return null;
    }
    try {
      return UUID.fromString(cursor);
    } catch (IllegalArgumentException e) {
      throw new ValidationException("cursor", "is not a valid cursor");
    }
  }
}
