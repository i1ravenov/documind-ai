package ai.documind.api.config;

import ai.documind.api.auth.AuthenticatedUserContextFilter;
import ai.documind.api.error.ProblemSecurityHandlers;
import ai.documind.api.tenant.TenantAccessFilter;
import ai.documind.tenant.application.MembershipLookup;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Stateless bearer-token security (ADR-0006): the API validates its own ES256 access tokens ({@code
 * JwtDecoder} from the auth module). Public: health, API docs, and the sign-in endpoints; {@code
 * /api/**} needs a valid token; anything else is denied. 401/403 are problem+json.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

  @Bean
  SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      ProblemSecurityHandlers problems,
      MembershipLookup memberships,
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver)
      throws Exception {
    return http
        // No cookie authenticates API calls. The refresh cookie (auth endpoints only) is
        // SameSite=Strict, which blocks cross-site use; see threat model S3.
        .csrf(csrf -> csrf.disable())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .httpBasic(basic -> basic.disable())
        .formLogin(form -> form.disable())
        .oauth2ResourceServer(
            oauth2 ->
                oauth2
                    .jwt(jwt -> {})
                    .authenticationEntryPoint(problems)
                    .accessDeniedHandler(problems))
        .exceptionHandling(e -> e.authenticationEntryPoint(problems).accessDeniedHandler(problems))
        .addFilterAfter(new AuthenticatedUserContextFilter(), BearerTokenAuthenticationFilter.class)
        // Tenant URLs: membership check + tenant context (DM-007), right after the user is known.
        .addFilterAfter(
            new TenantAccessFilter(memberships, exceptionResolver),
            AuthenticatedUserContextFilter.class)
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers(
                        "/actuator/health",
                        "/actuator/health/**",
                        "/actuator/info",
                        "/v3/api-docs/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html",
                        // Container error page for requests that already passed authorization.
                        "/error")
                    .permitAll()
                    .requestMatchers(
                        HttpMethod.POST,
                        "/api/v1/auth/register",
                        "/api/v1/auth/login",
                        "/api/v1/auth/refresh",
                        "/api/v1/auth/logout")
                    .permitAll()
                    .requestMatchers("/api/**")
                    .authenticated()
                    .anyRequest()
                    .denyAll())
        .build();
  }
}
