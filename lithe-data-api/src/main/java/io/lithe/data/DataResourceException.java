package io.lithe.data;

/** Raised for connection/resource acquisition or release failures. */
public class DataResourceException extends SqlExecutionException {
  public DataResourceException(String message, Throwable cause, String sqlState, int vendorCode) {
    super(message, cause, sqlState, vendorCode);
  }
}
