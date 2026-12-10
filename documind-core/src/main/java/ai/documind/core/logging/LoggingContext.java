package ai.documind.core.logging;

import ai.documind.common.tenant.TenantContext;
import org.slf4j.MDC;

/**
 * MDC keys shared by all log lines (docs/architecture/system-overview.md, "Logging"). Structured
 * ECS logging writes MDC entries as top-level JSON fields, so these become searchable in
 * CloudWatch.
 *
 * <p>Usage, wherever a {@link TenantContext} is bound:
 *
 * <pre>{@code
 * try (var ignored = LoggingContext.bind(context)) { ... }
 * }</pre>
 */
public final class LoggingContext {

  public static final String TRACE_ID = "traceId";
  public static final String TENANT_ID = "tenantId";
  public static final String USER_ID = "userId";
  public static final String DOCUMENT_ID = "documentId";
  public static final String JOB_ID = "jobId";

  private LoggingContext() {}

  /** Puts tenant and user into the MDC; closing restores the previous values. */
  public static Scope bind(TenantContext context) {
    Scope tenant = put(TENANT_ID, context.tenantId());
    Scope user = put(USER_ID, context.userId());
    return () -> {
      user.close();
      tenant.close();
    };
  }

  /** Puts one value (or removes it when {@code null}); closing restores the previous value. */
  public static Scope put(String key, Object value) {
    String previous = MDC.get(key);
    set(key, value == null ? null : value.toString());
    return () -> set(key, previous);
  }

  /** Current trace ID, or {@code null} outside a traced request or message. */
  public static String traceId() {
    return MDC.get(TRACE_ID);
  }

  private static void set(String key, String value) {
    if (value == null) {
      MDC.remove(key);
    } else {
      MDC.put(key, value);
    }
  }

  /** Restores the MDC on close; never throws. */
  @FunctionalInterface
  public interface Scope extends AutoCloseable {
    @Override
    void close();
  }
}
