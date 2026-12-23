package io.lithe.data;

/** Raised for transaction begin, commit, rollback and callback failures. */
public class TransactionException extends DataAccessException {
  public TransactionException(String message) {
    super(message);
  }

  public TransactionException(String message, Throwable cause) {
    super(message, cause);
  }

  public TransactionException(String message, Throwable cause, String sqlState, int vendorCode) {
    super(message, cause, sqlState, vendorCode);
  }
}
