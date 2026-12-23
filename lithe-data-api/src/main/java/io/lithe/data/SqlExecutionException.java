package io.lithe.data;

/** Raised for SQL execution, binding and connection failures. */
public class SqlExecutionException extends DataAccessException {
  public SqlExecutionException(String message) {
    super(message);
  }

  public SqlExecutionException(String message, Throwable cause) {
    super(message, cause);
  }

  public SqlExecutionException(String message, Throwable cause, String sqlState, int vendorCode) {
    super(message, cause, sqlState, vendorCode);
  }
}
