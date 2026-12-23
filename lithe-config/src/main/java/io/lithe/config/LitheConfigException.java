package io.lithe.config;

import io.lithe.common.LitheException;
import java.util.Objects;

/** Exception raised for configuration source loading, conversion, binding and validation errors. */
public class LitheConfigException extends LitheException {

  /** Configuration failure classification. */
  public enum Reason {
    SOURCE_LOAD_FAILED,
    MISSING_REQUIRED,
    INVALID_VALUE,
    UNSUPPORTED_TYPE,
    INVALID_DEFINITION
  }

  private final Reason reason;
  private final String key;

  public LitheConfigException(Reason reason, String key, String message) {
    super(message);
    this.reason = Objects.requireNonNull(reason, "reason");
    this.key = key;
  }

  public LitheConfigException(Reason reason, String key, String message, Throwable cause) {
    super(message, cause);
    this.reason = Objects.requireNonNull(reason, "reason");
    this.key = key;
  }

  public Reason reason() {
    return reason;
  }

  /** Returns the configuration key/path associated with the failure, when applicable. */
  public String key() {
    return key;
  }
}
