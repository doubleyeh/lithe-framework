package io.lithe.common;

/** Base runtime exception for all NOVA Framework modules. */
public class NovaException extends RuntimeException {

  /**
   * Creates an exception with a non-null message.
   *
   * @param message human-readable error description
   */
  public NovaException(String message) {
    super(message);
  }

  /**
   * Creates an exception with a non-null message and root cause.
   *
   * @param message human-readable error description
   * @param cause underlying failure
   */
  public NovaException(String message, Throwable cause) {
    super(message, cause);
  }
}
