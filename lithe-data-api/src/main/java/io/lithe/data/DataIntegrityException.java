package io.lithe.data;

/** Raised for data integrity violations. */
public class DataIntegrityException extends DataAccessException {
  public DataIntegrityException(String message) {
    super(message);
  }

  public DataIntegrityException(String message, Throwable cause, String sqlState, int vendorCode) {
    super(message, cause, sqlState, vendorCode);
  }
}
