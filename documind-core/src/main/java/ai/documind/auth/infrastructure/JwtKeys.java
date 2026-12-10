package ai.documind.auth.infrastructure;

import ai.documind.auth.application.AuthProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The ES256 (EC P-256) keys for access tokens: one signing key plus retired public keys still
 * accepted for verification. Key IDs ({@code kid}) are RFC 7638 thumbprints, so rotation needs no
 * extra configuration. Generate a key pair with:
 *
 * <pre>
 * openssl ecparam -name prime256v1 -genkey -noout | openssl pkcs8 -topk8 -nocrypt -out private.pem
 * openssl ec -in private.pem -pubout -out public.pem
 * </pre>
 */
public final class JwtKeys {

  private static final Logger log = LoggerFactory.getLogger(JwtKeys.class);

  private final ECKey signingKey;
  private final JWKSet verificationKeys;

  private JwtKeys(ECKey signingKey, List<ECKey> retiredPublicKeys) {
    this.signingKey = signingKey;
    List<JWK> verification = new ArrayList<>();
    verification.add(signingKey.toPublicJWK());
    verification.addAll(retiredPublicKeys);
    this.verificationKeys = new JWKSet(verification);
  }

  public static JwtKeys from(AuthProperties.Jwt config) {
    boolean configured = hasText(config.signingKey()) || hasText(config.publicKey());
    if (!configured) {
      if (!config.allowEphemeralKey()) {
        throw new IllegalStateException(
            "No JWT signing key configured. Set DOCUMIND_JWT_SIGNING_KEY and DOCUMIND_JWT_PUBLIC_KEY"
                + " (PEM, EC P-256), or documind.auth.jwt.allow-ephemeral-key=true for local use.");
      }
      log.warn("Using an ephemeral JWT signing key: access tokens become invalid on restart.");
      return new JwtKeys(generate(), List.of());
    }
    if (!hasText(config.signingKey()) || !hasText(config.publicKey())) {
      throw new IllegalStateException("Both the JWT signing key and its public key must be set.");
    }
    ECKey signing = toJwk(parsePublic(config.publicKey()), parsePrivate(config.signingKey()));
    List<ECKey> retired =
        config.previousPublicKeys().stream()
            .filter(JwtKeys::hasText)
            .map(pem -> toJwk(parsePublic(pem), null))
            .toList();
    return new JwtKeys(signing, retired);
  }

  /** Private signing key, with its {@code kid}. */
  public ECKey signingKey() {
    return signingKey;
  }

  /** Public keys accepted when verifying (current + retired). */
  public JWKSet verificationKeys() {
    return verificationKeys;
  }

  private static ECKey generate() {
    try {
      var generator = KeyPairGenerator.getInstance("EC");
      generator.initialize(new ECGenParameterSpec("secp256r1"));
      var pair = generator.generateKeyPair();
      return toJwk((ECPublicKey) pair.getPublic(), (ECPrivateKey) pair.getPrivate());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Cannot generate EC key pair", e);
    }
  }

  private static ECKey toJwk(ECPublicKey publicKey, ECPrivateKey privateKey) {
    try {
      var builder = new ECKey.Builder(Curve.P_256, publicKey).keyUse(KeyUse.SIGNATURE);
      if (privateKey != null) {
        builder.privateKey(privateKey);
      }
      return builder.keyIDFromThumbprint().build();
    } catch (JOSEException | IllegalArgumentException e) {
      throw new IllegalStateException("Invalid JWT key: must be EC P-256", e);
    }
  }

  private static ECPrivateKey parsePrivate(String pem) {
    try {
      var spec = new PKCS8EncodedKeySpec(decodePem(pem, "PRIVATE KEY"));
      return (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(spec);
    } catch (GeneralSecurityException | ClassCastException e) {
      throw new IllegalStateException("Invalid JWT signing key: expected PKCS#8 PEM, EC P-256", e);
    }
  }

  private static ECPublicKey parsePublic(String pem) {
    try {
      var spec = new X509EncodedKeySpec(decodePem(pem, "PUBLIC KEY"));
      return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(spec);
    } catch (GeneralSecurityException | ClassCastException e) {
      throw new IllegalStateException("Invalid JWT public key: expected PEM, EC P-256", e);
    }
  }

  private static byte[] decodePem(String pem, String type) {
    String body =
        pem.replace("-----BEGIN " + type + "-----", "")
            .replace("-----END " + type + "-----", "")
            .replaceAll("\\s", "");
    try {
      return Base64.getDecoder().decode(body);
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException("Malformed PEM (" + type + ")", e);
    }
  }

  private static boolean hasText(String value) {
    return value != null && !value.isBlank();
  }
}
