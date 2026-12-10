package ai.documind.api.audit;

import ai.documind.audit.application.AuditQueryService;
import ai.documind.audit.application.AuditQueryService.AuditPage;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AuditController {

  private final AuditQueryService audit;

  AuditController(AuditQueryService audit) {
    this.audit = audit;
  }

  /** Newest first; pass {@code nextCursor} back as {@code cursor} for the next page. */
  @GetMapping("/api/v1/tenants/{tenantId}/audit-events")
  AuditPage list(
      @PathVariable UUID tenantId,
      @RequestParam(required = false) String action,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "20") int limit) {
    return audit.list(tenantId, action, cursor, limit);
  }
}
