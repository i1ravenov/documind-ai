package ai.documind.auth.domain;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Password rules (PRD FR-1). Length over complexity rules, per NIST SP 800-63B. The upper bound is
 * bcrypt's: it only uses the first 72 bytes, and Spring Security rejects longer input.
 * Breached-password checking is P2.
 */
public final class PasswordPolicy {

  public static final int MAX_BYTES = 72;

  private final int minLength;

  public PasswordPolicy(int minLength) {
    this.minLength = minLength;
  }

  /** Human-readable problems; empty if the password is acceptable. */
  public List<String> check(String password, String email) {
    List<String> problems = new ArrayList<>();
    if (password.codePointCount(0, password.length()) < minLength) {
      problems.add("must be at least " + minLength + " characters long");
    }
    if (exceedsMaxBytes(password)) {
      problems.add("must be at most " + MAX_BYTES + " bytes in UTF-8 (about 72 Latin characters)");
    }
    if (password.isBlank()) {
      problems.add("must not be blank");
    }
    if (email != null
        && password.strip().toLowerCase(Locale.ROOT).equals(email.toLowerCase(Locale.ROOT))) {
      problems.add("must not be the email address");
    }
    return problems;
  }

  public static boolean exceedsMaxBytes(String password) {
    return password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES;
  }
}
