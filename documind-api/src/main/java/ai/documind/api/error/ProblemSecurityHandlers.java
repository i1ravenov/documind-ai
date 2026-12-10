package ai.documind.api.error;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * 401/403 raised inside the Spring Security filter chain (before any controller) are delegated to
 * Spring MVC's exception resolvers, so {@link ApiExceptionHandler} renders them exactly like
 * controller errors.
 */
@Component
public class ProblemSecurityHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

  private final HandlerExceptionResolver resolver;

  ProblemSecurityHandlers(
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
    this.resolver = resolver;
  }

  @Override
  public void commence(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException ex)
      throws IOException {
    resolve(request, response, ex, HttpServletResponse.SC_UNAUTHORIZED);
  }

  @Override
  public void handle(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex)
      throws IOException {
    resolve(request, response, ex, HttpServletResponse.SC_FORBIDDEN);
  }

  private void resolve(
      HttpServletRequest request, HttpServletResponse response, Exception ex, int fallbackStatus)
      throws IOException {
    if (resolver.resolveException(request, response, null, ex) == null) {
      response.sendError(fallbackStatus);
    }
  }
}
