package io.lithe.security;

import io.lithe.common.NovaException;
import java.util.Objects;

/** Exception raised by security components. */
public class NovaSecurityException extends NovaException {

  /** Security failure classification. */
  public enum Reason {
    INVALID_CONFIGURATION,
    INVALID_CREDENTIALS,
    INVALID_TOKEN,
    TOKEN_EXPIRED,
    INVALID_SIGNATURE,
    SESSION_EXPIRED,
    RATE_LIMITED
  }

  private final Reason reason;

  public NovaSecurityException(Reason reason, String message) {
    super(message);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public NovaSecurityException(Reason reason, String message, Throwable cause) {
    super(message, cause);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public Reason reason() {
    return reason;
  }
}
