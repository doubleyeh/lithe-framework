package io.lithe.data;

/** Raised when SQL or transaction operations exceed their timeout. */
public class DataTimeoutException extends SqlExecutionException {
  public DataTimeoutException(String message, Throwable cause, String sqlState, int vendorCode) {
    super(message, cause, sqlState, vendorCode);
  }
}
