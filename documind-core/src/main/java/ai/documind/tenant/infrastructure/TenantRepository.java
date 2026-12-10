package ai.documind.tenant.infrastructure;

import ai.documind.tenant.domain.Tenant;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface TenantRepository extends JpaRepository<Tenant, UUID> {

  /** Serializes membership changes per tenant (last-OWNER invariant under concurrency). */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<Tenant> findForUpdateById(UUID id);
}
