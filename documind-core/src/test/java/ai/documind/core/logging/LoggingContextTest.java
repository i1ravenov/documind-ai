package ai.documind.core.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ai.documind.common.tenant.TenantContext;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class LoggingContextTest {

  @AfterEach
  void clear() {
    MDC.clear();
  }

  @Test
  void bindsTenantAndUserAndRemovesThemOnClose() {
    UUID tenant = UUID.randomUUID();
    UUID user = UUID.randomUUID();
    try (var ignored = LoggingContext.bind(TenantContext.member(tenant, user))) {
      assertThat(MDC.get(LoggingContext.TENANT_ID)).isEqualTo(tenant.toString());
      assertThat(MDC.get(LoggingContext.USER_ID)).isEqualTo(user.toString());
    }
    assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
  }

  @Test
  void nestedScopesRestoreOuterValues() {
    UUID outerTenant = UUID.randomUUID();
    UUID user = UUID.randomUUID();
    try (var outer = LoggingContext.bind(TenantContext.member(outerTenant, user))) {
      try (var inner = LoggingContext.bind(TenantContext.user(user))) {
        assertThat(MDC.get(LoggingContext.TENANT_ID)).isNull();
      }
      assertThat(MDC.get(LoggingContext.TENANT_ID)).isEqualTo(outerTenant.toString());
    }
  }
}
