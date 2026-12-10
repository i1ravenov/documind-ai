package ai.documind.tenant.infrastructure;

import ai.documind.tenant.domain.Membership;
import ai.documind.tenant.domain.TenantRole;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MembershipRepository extends JpaRepository<Membership, Membership.Id> {

  List<Membership> findByIdTenantIdOrderByJoinedAt(UUID tenantId);

  long countByIdTenantIdAndRole(UUID tenantId, TenantRole role);
}
