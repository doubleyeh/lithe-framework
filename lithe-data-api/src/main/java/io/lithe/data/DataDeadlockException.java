package io.lithe.data;

/** Raised when MySQL reports a deadlock or serialization failure that may be retried. */
public class DataDeadlockException extends SqlExecutionException {

  public DataDeadlockException(String message) {
    super(message);
  }

  public DataDeadlockException(String message, Throwable cause) {
    super(message, cause);
  }

  public DataDeadlockException(String message, Throwable cause, String sqlState, int vendorCode) {
    super(message, cause, sqlState, vendorCode);
  }
}
