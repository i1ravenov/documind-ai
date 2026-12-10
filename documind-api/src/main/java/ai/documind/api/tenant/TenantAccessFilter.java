package ai.documind.api.tenant;

import ai.documind.common.error.NotFoundException;
import ai.documind.common.tenant.TenantContext;
import ai.documind.core.logging.LoggingContext;
import ai.documind.tenant.application.MembershipLookup;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Gate for {@code /api/v1/tenants/{tenantId}/**} (ADR-0005): the tenant comes from the URL path
 * only; the caller must be a member (cached lookup, {@link MembershipLookup}), otherwise 404 — the
 * same as for a tenant that does not exist. For members, the rest of the request runs with {@code
 * TenantContext.member(tenant, user)} bound, which every database transaction copies into row-level
 * security, and with {@code tenantId} in the logging MDC.
 *
 * <p>Runs inside Spring Security after authentication; anonymous requests pass through unchanged
 * and are rejected with 401 by authorization. Not a {@code @Component}: placed by {@code
 * SecurityConfig}.
 */
public class TenantAccessFilter extends OncePerRequestFilter {

  private static final Pattern TENANT_PATH = Pattern.compile("^/api/v1/tenants/([^/]+)(/.*)?$");

  private final MembershipLookup memberships;
  private final HandlerExceptionResolver exceptionResolver;

  public TenantAccessFilter(
      MembershipLookup memberships, HandlerExceptionResolver exceptionResolver) {
    this.memberships = memberships;
    this.exceptionResolver = exceptionResolver;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    var matcher =
        TENANT_PATH.matcher(request.getRequestURI().substring(request.getContextPath().length()));
    UUID userId = TenantContext.current().map(TenantContext::userId).orElse(null);
    if (!matcher.matches() || userId == null) {
      chain.doFilter(request, response);
      return;
    }
    Optional<UUID> tenantId = parse(matcher.group(1));
    if (tenantId.isEmpty() || memberships.roleOf(tenantId.get(), userId).isEmpty()) {
      reject(request, response);
      return;
    }
    var context = TenantContext.member(tenantId.get(), userId);
    try (var ignored = LoggingContext.bind(context)) {
      context.call(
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

  private void reject(HttpServletRequest request, HttpServletResponse response) throws IOException {
    var notFound = new NotFoundException("Tenant");
    if (exceptionResolver.resolveException(request, response, null, notFound) == null) {
      response.sendError(HttpServletResponse.SC_NOT_FOUND);
    }
  }

  private static Optional<UUID> parse(String value) {
    try {
      return Optional.of(UUID.fromString(value));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
