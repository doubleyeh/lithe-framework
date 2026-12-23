package io.lithe.web;

import io.lithe.common.LitheException;
import java.util.Objects;

/** Exception raised by the LITHE Web programming model. */
public class LitheWebException extends LitheException {

  /** Web failure classification. */
  public enum Reason {
    NEXT_ALREADY_CALLED,
    RESPONSE_COMMITTED,
    ROUTE_HANDLER_MISMATCH,
    INVALID_QUERY,
    INVALID_BODY,
    INVALID_PARAMETER,
    INVALID_RESPONSE_STATE,
    SERIALIZATION_FAILED,
    TOO_MANY_REQUESTS,
    REQUEST_TIMEOUT
  }

  private final Reason reason;

  public LitheWebException(Reason reason, String message) {
    super(message);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public LitheWebException(Reason reason, String message, Throwable cause) {
    super(message, cause);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public Reason reason() {
    return reason;
  }
}
