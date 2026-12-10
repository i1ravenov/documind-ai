package ai.documind.tenant.infrastructure;

import ai.documind.tenant.domain.Membership;
import ai.documind.tenant.domain.TenantRole;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MembershipRepository extends JpaRepository<Membership, Membership.Id> {

  List<Membership> findByIdTenantIdOrderByJoinedAt(UUID tenantId);

  long countByIdTenantIdAndRole(UUID tenantId, TenantRole role);

  /**
   * The user's role in an active tenant. Works with only the user bound (own-membership RLS rule).
   */
  @Query(
      "select m.role from Membership m, Tenant t"
          + " where t.id = m.id.tenantId and m.id.tenantId = :tenantId and m.id.userId = :userId"
          + " and t.status = 'ACTIVE'")
  Optional<TenantRole> findActiveRole(
      @Param("tenantId") UUID tenantId, @Param("userId") UUID userId);
}
