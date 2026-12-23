package io.lithe.http;

import io.lithe.common.NovaException;
import java.util.Objects;

/** Exception raised by HTTP runtime contracts and adapters. */
public class NovaHttpException extends NovaException {

  /** HTTP failure classification. */
  public enum Reason {
    START_FAILED,
    PAYLOAD_TOO_LARGE,
    BODY_READ_FAILED,
    CONNECTION_ABORTED,
    INVALID_RESPONSE_STATE
  }

  private final Reason reason;

  public NovaHttpException(Reason reason, String message) {
    super(message);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public NovaHttpException(Reason reason, String message, Throwable cause) {
    super(message, cause);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public Reason reason() {
    return reason;
  }
}
