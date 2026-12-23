package io.lithe.router;

import io.lithe.common.NovaException;
import java.util.Objects;

/** Exception raised for routing definition conflicts or invalid request paths. */
public class NovaRouterException extends NovaException {

  /** Routing failure classification. */
  public enum Reason {
    INVALID_PATTERN,
    ROUTE_CONFLICT,
    DUPLICATE_ROUTE_ID,
    INVALID_PATH
  }

  private final Reason reason;

  public NovaRouterException(Reason reason, String message) {
    super(message);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public NovaRouterException(Reason reason, String message, Throwable cause) {
    super(message, cause);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public Reason reason() {
    return reason;
  }
}
