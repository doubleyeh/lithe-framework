package io.lithe.config;

import java.util.Locale;

final class SensitiveKeys {

  private SensitiveKeys() {}

  static boolean isSensitive(String key) {
    if (key == null) {
      return false;
    }
    String lower = key.toLowerCase(Locale.ROOT);
    return lower.contains("password")
        || lower.contains("passwd")
        || lower.contains("secret")
        || lower.contains("token")
        || lower.contains("credential")
        || lower.contains("private-key")
        || lower.contains("privatekey")
        || lower.contains("api-key")
        || lower.contains("apikey")
        || lower.contains("access-key")
        || lower.contains("accesskey");
  }
}
