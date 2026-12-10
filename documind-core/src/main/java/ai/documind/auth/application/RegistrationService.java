package ai.documind.auth.application;

import ai.documind.auth.application.AuthViews.RegisterCommand;
import ai.documind.auth.application.AuthViews.UserView;
import ai.documind.auth.domain.PasswordPolicy;
import ai.documind.auth.domain.UserAccount;
import ai.documind.auth.infrastructure.UserAccountRepository;
import ai.documind.common.audit.AuditActions;
import ai.documind.common.audit.AuditEvent;
import ai.documind.common.error.DocumindException;
import ai.documind.common.error.ErrorCode;
import ai.documind.common.error.FieldViolation;
import ai.documind.common.error.ValidationException;
import ai.documind.common.id.UuidV7Generator;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {

  private final UserAccountRepository users;
  private final PasswordEncoder passwordEncoder;
  private final PasswordPolicy passwordPolicy;
  private final UuidV7Generator ids;
  private final Clock clock;
  private final ApplicationEventPublisher events;

  RegistrationService(
      UserAccountRepository users,
      PasswordEncoder passwordEncoder,
      AuthProperties properties,
      UuidV7Generator ids,
      Clock clock,
      ApplicationEventPublisher events) {
    this.events = events;
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.passwordPolicy = new PasswordPolicy(properties.password().minLength());
    this.ids = ids;
    this.clock = clock;
  }

  /**
   * Creates an active account. Revealing that an email is taken (409) is accepted for usability;
   * enumeration is limited by rate limiting on auth endpoints (DM-031).
   */
  @Transactional
  public UserView register(RegisterCommand command) {
    String email = normalizeEmail(command.email());
    var problems = passwordPolicy.check(command.password(), email);
    if (!problems.isEmpty()) {
      throw new ValidationException(
          problems.stream().map(p -> new FieldViolation("password", p)).toList());
    }
    if (users.existsByEmail(email)) {
      throw new DocumindException(
          ErrorCode.CONFLICT, "An account with this email address already exists.");
    }
    var user =
        UserAccount.register(
            ids.next(),
            email,
            passwordEncoder.encode(command.password()),
            command.displayName().strip(),
            clock.instant());
    // Flush now so a concurrent duplicate fails here (409 via DuplicateKeyException), not at
    // commit.
    users.saveAndFlush(user);
    events.publishEvent(
        AuditEvent.global(AuditActions.USER_REGISTERED, user.id(), "USER", user.id(), Map.of()));
    return new UserView(user.id(), user.email(), user.displayName());
  }

  static String normalizeEmail(String email) {
    return email.strip().toLowerCase(Locale.ROOT);
  }
}
