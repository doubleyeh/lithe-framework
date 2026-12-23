package io.lithe.data;

/** Raised when a database constraint (unique/foreign key/not null) is violated. */
public class DataConstraintViolationException extends DataIntegrityException {
  public DataConstraintViolationException(
      String message, Throwable cause, String sqlState, int vendorCode) {
    super(message, cause, sqlState, vendorCode);
  }
}
