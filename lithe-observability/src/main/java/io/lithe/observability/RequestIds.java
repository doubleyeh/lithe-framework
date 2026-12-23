package io.lithe.observability;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Request id generation and validation utilities. */
public final class RequestIds {

  private static final Pattern VALID = Pattern.compile("[A-Za-z0-9._-]{1,128}");

  private RequestIds() {}

  public static String generate() {
    return UUID.randomUUID().toString();
  }

  public static boolean isValid(String value) {
    return value != null && VALID.matcher(value).matches();
  }

  public static String resolveIncoming(String incoming) {
    return isValid(incoming) ? Objects.requireNonNull(incoming) : generate();
  }
}
