package ai.documind.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.documind.auth.application.AuthProperties;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

class JwtKeysTest {

  @Test
  void loadsPemKeysAndUsesTheThumbprintAsKeyId() throws Exception {
    KeyPair pair = ecKeyPair("secp256r1");
    KeyPair retired = ecKeyPair("secp256r1");
    var keys =
        JwtKeys.from(config(privatePem(pair), publicPem(pair), List.of(publicPem(retired)), false));

    assertThat(keys.signingKey().isPrivate()).isTrue();
    assertThat(keys.signingKey().getKeyID())
        .isEqualTo(keys.signingKey().computeThumbprint().toString());
    assertThat(keys.verificationKeys().getKeys()).hasSize(2).noneMatch(k -> k.isPrivate());
  }

  @Test
  void refusesToStartWithoutAKeyUnlessEphemeralKeysAreAllowed() {
    assertThatThrownBy(() -> JwtKeys.from(config(null, null, List.of(), false)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("DOCUMIND_JWT_SIGNING_KEY");
    assertThat(JwtKeys.from(config(null, null, List.of(), true)).signingKey().isPrivate()).isTrue();
  }

  @Test
  void rejectsAHalfConfiguredOrWrongCurveKey() throws Exception {
    KeyPair pair = ecKeyPair("secp256r1");
    assertThatThrownBy(() -> JwtKeys.from(config(privatePem(pair), null, List.of(), false)))
        .isInstanceOf(IllegalStateException.class);

    KeyPair p384 = ecKeyPair("secp384r1");
    assertThatThrownBy(
            () -> JwtKeys.from(config(privatePem(p384), publicPem(p384), List.of(), false)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("P-256");
  }

  private static AuthProperties.Jwt config(
      String signing, String publicKey, List<String> previous, boolean ephemeral) {
    return new AuthProperties.Jwt(
        "documind",
        "documind-api",
        Duration.ofMinutes(15),
        Duration.ofSeconds(30),
        signing,
        publicKey,
        previous,
        ephemeral);
  }

  private static KeyPair ecKeyPair(String curve) throws Exception {
    var generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new ECGenParameterSpec(curve));
    return generator.generateKeyPair();
  }

  private static String privatePem(KeyPair pair) {
    return pem("PRIVATE KEY", pair.getPrivate().getEncoded());
  }

  private static String publicPem(KeyPair pair) {
    return pem("PUBLIC KEY", pair.getPublic().getEncoded());
  }

  private static String pem(String type, byte[] der) {
    return "-----BEGIN "
        + type
        + "-----\n"
        + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(der)
        + "\n-----END "
        + type
        + "-----\n";
  }
}
