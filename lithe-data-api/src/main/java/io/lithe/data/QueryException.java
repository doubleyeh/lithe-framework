package io.lithe.data;

/** Raised when ORM query construction or execution fails. */
public class QueryException extends DataAccessException {
  public QueryException(String message) {
    super(message);
  }

  public QueryException(String message, Throwable cause) {
    super(message, cause);
  }
}
