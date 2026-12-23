package io.lithe.data;

/** Base exception for ORM operations. */
public class PersistenceException extends DataAccessException {
  public PersistenceException(String message) {
    super(message);
  }

  public PersistenceException(String message, Throwable cause) {
    super(message, cause);
  }
}
