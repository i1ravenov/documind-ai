package ai.documind.auth.infrastructure;

import ai.documind.auth.domain.UserAccount;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID> {

  boolean existsByEmail(String email);

  Optional<UserAccount> findByEmail(String email);

  /**
   * Row lock for the login transaction, so concurrent wrong passwords cannot lose counter updates.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<UserAccount> findForUpdateByEmail(String email);
}
