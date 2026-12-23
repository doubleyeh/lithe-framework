package io.lithe.di;

import io.lithe.common.LitheException;
import java.util.Objects;

/** Exception raised for bean definition, resolution and container lifecycle failures. */
public class LitheBeanException extends LitheException {

  /** Bean failure classification. */
  public enum Reason {
    INVALID_DEFINITION,
    DUPLICATE_BEAN,
    NO_SUCH_BEAN,
    MULTIPLE_CANDIDATES,
    CIRCULAR_DEPENDENCY,
    CREATION_FAILED,
    INITIALIZATION_FAILED,
    DESTROY_FAILED,
    CONTAINER_NOT_READY,
    CONTAINER_FAILED,
    CONTAINER_STOPPED
  }

  private final Reason reason;

  public LitheBeanException(Reason reason, String message) {
    super(message);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public LitheBeanException(Reason reason, String message, Throwable cause) {
    super(message, cause);
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  public Reason reason() {
    return reason;
  }
}
