package ai.documind.audit.application;

import ai.documind.common.audit.AuditEvent;
import ai.documind.common.id.UuidV7Generator;
import ai.documind.common.request.RequestOrigin;
import ai.documind.core.logging.LoggingContext;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes {@link AuditEvent}s to {@code audit_event}, synchronously and in the publisher's
 * transaction: the entry commits or rolls back together with the change it describes, and a failed
 * audit write fails the operation. Adds where the request came from ({@link RequestOrigin}) and the
 * trace ID, so an entry can be matched to logs.
 *
 * <p>The application role may only INSERT and SELECT this table, and row-level security only
 * accepts entries for the current tenant or global ones (V3 migration).
 */
@Component
class AuditLog {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final JdbcClient jdbc;
  private final UuidV7Generator ids;
  private final Clock clock;

  AuditLog(JdbcClient jdbc, UuidV7Generator ids, Clock clock) {
    this.jdbc = jdbc;
    this.ids = ids;
    this.clock = clock;
  }

  @EventListener
  void record(AuditEvent event) {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException(
          "Audit event " + event.action() + " published outside a transaction");
    }
    var origin = RequestOrigin.current();
    jdbc.sql(
            """
            INSERT INTO audit_event
              (id, tenant_id, actor_id, action, target_type, target_id, details,
               ip, user_agent, trace_id, created_at)
            VALUES (:id, :tenantId, :actorId, :action, :targetType, :targetId, CAST(:details AS jsonb),
                    CAST(:ip AS inet), :userAgent, :traceId, :createdAt)""")
        .param("id", ids.next())
        .param("tenantId", event.tenantId())
        .param("actorId", event.actorId())
        .param("action", event.action())
        .param("targetType", event.targetType())
        .param("targetId", event.targetId())
        .param("details", JSON.writeValueAsString(event.details()))
        .param("ip", origin.map(RequestOrigin::ip).orElse(null))
        .param("userAgent", origin.map(RequestOrigin::userAgent).orElse(null))
        .param("traceId", LoggingContext.traceId())
        .param("createdAt", OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC))
        .update();
  }
}
