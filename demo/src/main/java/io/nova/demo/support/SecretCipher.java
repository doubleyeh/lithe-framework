package io.nova.demo.support;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** 敏感配置信封加密（AES-256-GCM），密文格式与 mini-mall 一致：enc:Base64(nonce || ciphertext || tag)。 */
public final class SecretCipher {

  private static final String PREFIX = "enc:";
  private static final String TRANSFORMATION = "AES/GCM/NoPadding";
  private static final int NONCE_LENGTH = 12;
  private static final int TAG_BITS = 128;

  private final SecretKey masterKey;
  private final SecureRandom random = new SecureRandom();

  public SecretCipher(String configuredMasterKey) {
    this.masterKey = loadKey(configuredMasterKey);
  }

  public String encrypt(String plain) {
    if (plain == null || plain.isEmpty() || masterKey == null) {
      return plain;
    }
    try {
      byte[] nonce = new byte[NONCE_LENGTH];
      random.nextBytes(nonce);
      Cipher cipher = Cipher.getInstance(TRANSFORMATION);
      cipher.init(Cipher.ENCRYPT_MODE, masterKey, new GCMParameterSpec(TAG_BITS, nonce));
      byte[] sealed = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
      byte[] combined = new byte[nonce.length + sealed.length];
      System.arraycopy(nonce, 0, combined, 0, nonce.length);
      System.arraycopy(sealed, 0, combined, nonce.length, sealed.length);
      return PREFIX + Base64.getEncoder().encodeToString(combined);
    } catch (Exception ex) {
      throw new IllegalStateException("敏感配置加密失败", ex);
    }
  }

  public String decrypt(String stored) {
    if (stored == null || stored.isEmpty() || !stored.startsWith(PREFIX)) {
      return stored;
    }
    if (masterKey == null) {
      throw new IllegalStateException("存在密文配置,但没有配置 demo.secret-master-key");
    }
    try {
      byte[] combined = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
      byte[] nonce = new byte[NONCE_LENGTH];
      System.arraycopy(combined, 0, nonce, 0, NONCE_LENGTH);
      Cipher cipher = Cipher.getInstance(TRANSFORMATION);
      cipher.init(Cipher.DECRYPT_MODE, masterKey, new GCMParameterSpec(TAG_BITS, nonce));
      byte[] plain = cipher.doFinal(combined, NONCE_LENGTH, combined.length - NONCE_LENGTH);
      return new String(plain, StandardCharsets.UTF_8);
    } catch (Exception ex) {
      throw new IllegalStateException("敏感配置解密失败(主密钥不匹配或密文被篡改)", ex);
    }
  }

  private static SecretKey loadKey(String configured) {
    if (configured == null || configured.isBlank()) {
      return null;
    }
    byte[] keyBytes = Base64.getDecoder().decode(configured.trim());
    if (keyBytes.length != 32) {
      throw new IllegalStateException("demo.secret-master-key 必须是 Base64 的 32 字节");
    }
    return new SecretKeySpec(keyBytes, "AES");
  }
}
