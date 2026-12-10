package ai.documind.api.tenant;

import ai.documind.tenant.application.InvitationService;
import ai.documind.tenant.application.MemberService;
import ai.documind.tenant.application.TenantViews.CreatedInvitation;
import ai.documind.tenant.application.TenantViews.InvitationView;
import ai.documind.tenant.application.TenantViews.MemberView;
import ai.documind.tenant.domain.TenantRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Members and invitations of a tenant, plus accepting an invitation. */
@RestController
class MemberController {

  private final MemberService members;
  private final InvitationService invitations;

  MemberController(MemberService members, InvitationService invitations) {
    this.members = members;
    this.invitations = invitations;
  }

  record ChangeRoleRequest(@NotNull TenantRole role) {}

  record InvitationRequest(
      @NotBlank @Email @Size(max = 254) String email, @NotNull TenantRole role) {}

  @GetMapping("/api/v1/tenants/{tenantId}/members")
  List<MemberView> list(@PathVariable UUID tenantId) {
    return members.list(tenantId);
  }

  @PatchMapping("/api/v1/tenants/{tenantId}/members/{userId}")
  MemberView changeRole(
      @PathVariable UUID tenantId,
      @PathVariable UUID userId,
      @Valid @RequestBody ChangeRoleRequest request) {
    return members.changeRole(tenantId, userId, request.role());
  }

  @DeleteMapping("/api/v1/tenants/{tenantId}/members/{userId}")
  ResponseEntity<Void> remove(@PathVariable UUID tenantId, @PathVariable UUID userId) {
    members.remove(tenantId, userId);
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/api/v1/tenants/{tenantId}/invitations")
  ResponseEntity<CreatedInvitation> invite(
      @PathVariable UUID tenantId, @Valid @RequestBody InvitationRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(invitations.invite(tenantId, request.email(), request.role()));
  }

  @GetMapping("/api/v1/tenants/{tenantId}/invitations")
  List<InvitationView> pendingInvitations(@PathVariable UUID tenantId) {
    return invitations.listPending(tenantId);
  }

  @PostMapping("/api/v1/invitations/{token}/accept")
  MemberView accept(@PathVariable String token) {
    return invitations.accept(token);
  }
}
