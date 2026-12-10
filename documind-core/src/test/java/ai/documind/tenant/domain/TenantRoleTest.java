package ai.documind.tenant.domain;

import static ai.documind.tenant.domain.TenantRole.ADMIN;
import static ai.documind.tenant.domain.TenantRole.MEMBER;
import static ai.documind.tenant.domain.TenantRole.OWNER;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TenantRoleTest {

  @Test
  void onlyOwnersManageTenantSettings() {
    assertThat(OWNER.canManageTenantSettings()).isTrue();
    assertThat(ADMIN.canManageTenantSettings()).isFalse();
    assertThat(MEMBER.canManageTenantSettings()).isFalse();
  }

  @Test
  void adminsCannotGrantMoreThanMember() {
    assertThat(ADMIN.canInviteAs(MEMBER)).isTrue();
    assertThat(ADMIN.canInviteAs(ADMIN)).isFalse();
    assertThat(ADMIN.canChangeRole(MEMBER, ADMIN)).isFalse();
    assertThat(ADMIN.canChangeRole(ADMIN, MEMBER)).isFalse();
    assertThat(ADMIN.canChangeRole(MEMBER, OWNER)).isFalse();
  }

  @Test
  void nobodyInvitesOwnersAndMembersManageNothing() {
    assertThat(OWNER.canInviteAs(OWNER)).isFalse();
    assertThat(OWNER.canInviteAs(ADMIN)).isTrue();
    for (TenantRole role : TenantRole.values()) {
      assertThat(MEMBER.canInviteAs(role)).isFalse();
      assertThat(MEMBER.canRemove(role)).isFalse();
      assertThat(OWNER.canRemove(role)).isTrue();
    }
    assertThat(ADMIN.canRemove(MEMBER)).isTrue();
    assertThat(ADMIN.canRemove(ADMIN)).isFalse();
    assertThat(ADMIN.canRemove(OWNER)).isFalse();
  }
}
