package ai.documind.api.logging;

import ai.documind.common.request.RequestOrigin;
import ai.documind.core.logging.LoggingContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gives every request a trace ID: put into the MDC (so every log line carries it), returned in the
 * {@code X-Request-Id} response header, and included as {@code traceId} in problem responses. A
 * well-formed incoming {@code X-Request-Id} is reused so clients can correlate; anything else is
 * replaced, which also prevents log injection through the header. Also binds the {@link
 * RequestOrigin} (client address, user agent) for audit entries.
 *
 * <p>First filter in the chain, ahead of Spring Security (order -100), so authentication errors are
 * traced too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

  public static final String HEADER = "X-Request-Id";
  private static final String ATTRIBUTE = TraceIdFilter.class.getName() + ".traceId";
  private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._-]{8,64}");

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String traceId = traceIdFor(request);
    response.setHeader(HEADER, traceId);
    var origin = new RequestOrigin(request.getRemoteAddr(), request.getHeader("User-Agent"));
    try (var ignored = LoggingContext.put(LoggingContext.TRACE_ID, traceId)) {
      origin.call(
          () -> {
            chain.doFilter(request, response);
            return null;
          });
    } catch (IOException | ServletException | RuntimeException e) {
      throw e;
    } catch (Exception e) {
      throw new ServletException(e);
    }
  }

  // Error dispatches (container error page) keep the original request's ID.
  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  private static String traceIdFor(HttpServletRequest request) {
    if (request.getAttribute(ATTRIBUTE) instanceof String existing) {
      return existing;
    }
    String incoming = request.getHeader(HEADER);
    String traceId =
        incoming != null && SAFE_ID.matcher(incoming).matches()
            ? incoming
            : UUID.randomUUID().toString().replace("-", "");
    request.setAttribute(ATTRIBUTE, traceId);
    return traceId;
  }
}
