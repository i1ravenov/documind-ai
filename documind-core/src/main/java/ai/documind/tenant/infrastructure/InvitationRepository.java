package ai.documind.tenant.infrastructure;

import ai.documind.tenant.domain.Invitation;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface InvitationRepository extends JpaRepository<Invitation, UUID> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<Invitation> findForUpdateByTokenHash(byte[] tokenHash);

  Optional<Invitation> findByTenantIdAndEmailAndStatus(
      UUID tenantId, String email, Invitation.Status status);

  List<Invitation> findByTenantIdAndStatusOrderByCreatedAt(UUID tenantId, Invitation.Status status);
}
