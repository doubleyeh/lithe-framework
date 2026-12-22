package io.nova.demo.support;

import org.mindrot.jbcrypt.BCrypt;

/** BCrypt 校验：存量库的密码是 BCrypt(cost 10) 哈希，必须原样兼容。 */
public final class Passwords {

  private Passwords() {}

  public static String encode(String raw) {
    return BCrypt.hashpw(raw, BCrypt.gensalt(10));
  }

  public static boolean matches(String raw, String hashed) {
    if (hashed == null || hashed.isBlank() || raw == null) {
      return false;
    }
    try {
      return BCrypt.checkpw(raw, hashed);
    } catch (IllegalArgumentException ex) {
      return false;
    }
  }

  /** 生成一次性明文密码（仅作随机串，不落库、不写日志）。 */
  public static String random() {
    return java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16);
  }
}
