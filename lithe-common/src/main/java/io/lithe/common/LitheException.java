package io.lithe.common;

/** Base runtime exception for all LITHE Framework modules. */
public class LitheException extends RuntimeException {

  /**
   * Creates an exception with a non-null message.
   *
   * @param message human-readable error description
   */
  public LitheException(String message) {
    super(message);
  }

  /**
   * Creates an exception with a non-null message and root cause.
   *
   * @param message human-readable error description
   * @param cause underlying failure
   */
  public LitheException(String message, Throwable cause) {
    super(message, cause);
  }
}
