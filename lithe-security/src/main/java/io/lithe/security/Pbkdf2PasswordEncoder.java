package io.lithe.security;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** PBKDF2-HMAC-SHA256 password encoder with per-password random salt. */
public final class Pbkdf2PasswordEncoder implements PasswordEncoder {

  private static final String PREFIX = "pbkdf2_sha256";
  private static final int DEFAULT_ITERATIONS = 120_000;
  private static final int MIN_ITERATIONS = 10_000;
  private static final int SALT_BYTES = 16;
  private static final int KEY_BITS = 256;

  private final int iterations;
  private final SecureRandom random = new SecureRandom();

  public Pbkdf2PasswordEncoder() {
    this(DEFAULT_ITERATIONS);
  }

  public Pbkdf2PasswordEncoder(int iterations) {
    if (iterations < MIN_ITERATIONS) {
      throw new IllegalArgumentException("iterations must be >= " + MIN_ITERATIONS);
    }
    this.iterations = iterations;
  }

  @Override
  public String encode(CharSequence rawPassword) {
    Objects.requireNonNull(rawPassword, "rawPassword");
    if (rawPassword.length() == 0) {
      throw new IllegalArgumentException("rawPassword must not be empty");
    }
    byte[] salt = new byte[SALT_BYTES];
    random.nextBytes(salt);
    byte[] hash = derive(rawPassword, salt, iterations);
    Base64.Encoder encoder = Base64.getEncoder();
    return PREFIX
        + "$"
        + iterations
        + "$"
        + encoder.encodeToString(salt)
        + "$"
        + encoder.encodeToString(hash);
  }

  @Override
  public boolean matches(CharSequence rawPassword, String encodedPassword) {
    if (rawPassword == null || encodedPassword == null) {
      return false;
    }
    String[] parts = encodedPassword.split("\\$");
    if (parts.length != 4 || !PREFIX.equals(parts[0])) {
      return false;
    }
    int round;
    byte[] salt;
    byte[] expected;
    try {
      round = Integer.parseInt(parts[1]);
      if (round < MIN_ITERATIONS) {
        return false;
      }
      salt = Base64.getDecoder().decode(parts[2]);
      expected = Base64.getDecoder().decode(parts[3]);
    } catch (IllegalArgumentException ex) {
      return false;
    }
    if (salt.length == 0 || expected.length == 0) {
      return false;
    }
    byte[] actual = derive(rawPassword, salt, round);
    return MessageDigest.isEqual(expected, actual);
  }

  private static byte[] derive(CharSequence password, byte[] salt, int iterations) {
    char[] chars = password.toString().toCharArray();
    PBEKeySpec spec = new PBEKeySpec(chars, salt, iterations, KEY_BITS);
    try {
      return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    } catch (GeneralSecurityException ex) {
      throw new LitheSecurityException(
          LitheSecurityException.Reason.INVALID_CONFIGURATION, "PBKDF2 is not available", ex);
    } finally {
      spec.clearPassword();
      java.util.Arrays.fill(chars, '\0');
    }
  }
}
