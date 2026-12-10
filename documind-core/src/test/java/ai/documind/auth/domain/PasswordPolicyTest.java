package ai.documind.auth.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PasswordPolicyTest {

  private final PasswordPolicy policy = new PasswordPolicy(12);

  @Test
  void acceptsALongPassphrase() {
    assertThat(policy.check("correct horse battery", "a@example.test")).isEmpty();
  }

  @Test
  void rejectsShortPasswords() {
    assertThat(policy.check("short", "a@example.test")).anyMatch(p -> p.contains("at least 12"));
  }

  @Test
  void countsCharactersNotUtf16Units() {
    // 11 emoji are 22 UTF-16 units but only 11 characters.
    assertThat(policy.check("😀".repeat(11), null)).anyMatch(p -> p.contains("at least 12"));
  }

  @Test
  void rejectsPasswordsBcryptWouldTruncate() {
    assertThat(policy.check("a".repeat(73), null)).anyMatch(p -> p.contains("72 bytes"));
    // 19 four-byte characters = 76 bytes, although only 19 characters.
    assertThat(policy.check("😀".repeat(19), null)).anyMatch(p -> p.contains("72 bytes"));
    assertThat(policy.check("a".repeat(72), null)).isEmpty();
  }

  @Test
  void rejectsTheEmailAddressAsPassword() {
    assertThat(policy.check("Long.Person@Example.test", "long.person@example.test"))
        .anyMatch(p -> p.contains("email"));
  }
}
