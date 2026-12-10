package ai.documind.common.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class TenantContextTest {

  private final UUID tenant = UUID.randomUUID();
  private final UUID user = UUID.randomUUID();

  @Test
  void isUnboundOutsideAScope() {
    assertThat(TenantContext.current()).isEmpty();
  }

  @Test
  void isBoundOnlyInsideTheScopeAndNestedScopesRestoreTheOuterOne() {
    var outer = TenantContext.member(tenant, user);
    var inner = TenantContext.user(user);
    outer.run(
        () -> {
          assertThat(TenantContext.current()).contains(outer);
          inner.run(() -> assertThat(TenantContext.current()).contains(inner));
          assertThat(TenantContext.current()).contains(outer);
        });
    assertThat(TenantContext.current()).isEmpty();
  }

  @Test
  void isNotInheritedByPlainThreads() throws Exception {
    var seen = new Object[1];
    TenantContext.tenant(tenant)
        .run(
            () -> {
              Thread t = Thread.ofVirtual().start(() -> seen[0] = TenantContext.current());
              try {
                t.join();
              } catch (InterruptedException e) {
                throw new IllegalStateException(e);
              }
            });
    assertThat(seen[0]).isEqualTo(java.util.Optional.empty());
  }

  @Test
  void rejectsMissingIdentifiers() {
    assertThatThrownBy(() -> new TenantContext(null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> TenantContext.member(tenant, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> TenantContext.user(null)).isInstanceOf(IllegalArgumentException.class);
  }
}
