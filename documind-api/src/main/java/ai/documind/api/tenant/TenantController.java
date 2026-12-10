package ai.documind.api.tenant;

import ai.documind.tenant.application.TenantService;
import ai.documind.tenant.application.TenantViews.TenantView;
import ai.documind.tenant.domain.Tenant;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tenants")
class TenantController {

  private final TenantService tenants;

  TenantController(TenantService tenants) {
    this.tenants = tenants;
  }

  record CreateTenantRequest(
      @NotBlank @Size(max = 120) String name,
      @NotBlank
          @Pattern(regexp = Tenant.SLUG_PATTERN, message = "3-48 lowercase letters, digits or '-'")
          String slug) {}

  record UpdateTenantRequest(@NotBlank @Size(max = 120) String name) {}

  @PostMapping
  ResponseEntity<TenantView> create(@Valid @RequestBody CreateTenantRequest request) {
    var tenant = tenants.create(request.name(), request.slug());
    return ResponseEntity.created(URI.create("/api/v1/tenants/" + tenant.id())).body(tenant);
  }

  @GetMapping("/{tenantId}")
  TenantView get(@PathVariable UUID tenantId) {
    return tenants.get(tenantId);
  }

  @PatchMapping("/{tenantId}")
  TenantView rename(@PathVariable UUID tenantId, @Valid @RequestBody UpdateTenantRequest request) {
    return tenants.rename(tenantId, request.name());
  }
}
