package io.lithe.json;

import io.lithe.common.LitheException;
import java.util.Objects;

/** Exception raised for JSON encoding/decoding failures. */
public class LitheJsonException extends LitheException {

  /** JSON failure classification. */
  public enum Reason {
    MALFORMED_JSON,
    TYPE_MISMATCH,
    UNSUPPORTED_TYPE,
    INPUT_TOO_LARGE,
    ENCODE_FAILED
  }

  private final Reason reason;

  public LitheJsonException(Reason reason, String message) {
    super(message);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public LitheJsonException(Reason reason, String message, Throwable cause) {
    super(message, cause);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public Reason reason() {
    return reason;
  }
}
