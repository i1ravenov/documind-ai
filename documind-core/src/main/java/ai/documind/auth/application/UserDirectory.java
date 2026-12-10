package ai.documind.auth.application;

import ai.documind.auth.domain.UserAccount;
import ai.documind.auth.infrastructure.UserAccountRepository;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read access to user identities for other modules (they never touch auth's repositories). */
@Service
public class UserDirectory {

  public record UserSummary(UUID id, String email, String displayName) {}

  private final UserAccountRepository users;

  UserDirectory(UserAccountRepository users) {
    this.users = users;
  }

  @Transactional(readOnly = true)
  public Optional<UserSummary> findById(UUID id) {
    return users.findById(id).map(UserDirectory::summary);
  }

  @Transactional(readOnly = true)
  public Optional<UserSummary> findByEmail(String email) {
    return users.findByEmail(email.strip().toLowerCase(Locale.ROOT)).map(UserDirectory::summary);
  }

  @Transactional(readOnly = true)
  public Map<UUID, UserSummary> findByIds(Collection<UUID> ids) {
    return users.findAllById(ids).stream()
        .map(UserDirectory::summary)
        .collect(Collectors.toMap(UserSummary::id, Function.identity()));
  }

  private static UserSummary summary(UserAccount user) {
    return new UserSummary(user.id(), user.email(), user.displayName());
  }
}
