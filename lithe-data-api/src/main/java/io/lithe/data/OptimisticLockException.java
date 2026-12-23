package io.lithe.data;

/** Raised when optimistic version conflict is detected. */
public class OptimisticLockException extends PersistenceException {
  public OptimisticLockException(String message) {
    super(message);
  }

  public OptimisticLockException(String message, Throwable cause) {
    super(message, cause);
  }
}
