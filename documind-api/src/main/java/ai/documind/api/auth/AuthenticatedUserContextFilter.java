package ai.documind.api.auth;

import ai.documind.common.tenant.TenantContext;
import ai.documind.core.logging.LoggingContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * After bearer-token authentication, binds the user (without a tenant) as {@link TenantContext} and
 * to the logging MDC for the rest of the request. Tenant-scoped requests re-bind with the tenant
 * after the membership check (DM-007). Not a {@code @Component}: it is placed inside the Spring
 * Security chain by {@code SecurityConfig}.
 */
public class AuthenticatedUserContextFilter extends OncePerRequestFilter {

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    if (!(SecurityContextHolder.getContext().getAuthentication()
        instanceof JwtAuthenticationToken jwt)) {
      chain.doFilter(request, response);
      return;
    }
    // The decoder has already verified that the subject is a UUID.
    var context = TenantContext.user(UUID.fromString(jwt.getToken().getSubject()));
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
}
