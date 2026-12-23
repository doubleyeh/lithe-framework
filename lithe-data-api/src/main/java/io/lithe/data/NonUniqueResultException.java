package io.lithe.data;

/** Raised when a single-row query returns more than one row. */
public class NonUniqueResultException extends DataAccessException {
  public NonUniqueResultException(String message) {
    super(message);
  }
}
