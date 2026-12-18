package io.nova.jdbc;

import io.nova.common.NovaException;
import java.util.Objects;

/** Exception raised by JDBC infrastructure, SQL mapping and transactions. */
public class NovaDataException extends NovaException {

  /** Data access failure classification. */
  public enum Reason {
    INVALID_CONFIGURATION,
    CONNECTION_FAILED,
    POOL_EXHAUSTED,
    POOL_CLOSED,
    SQL_ERROR,
    MAPPING_FAILED,
    NAMED_PARAMETER,
    TRANSACTION_FAILED
  }

  private final Reason reason;
  private final String sqlState;
  private final int errorCode;

  public NovaDataException(Reason reason, String message) {
    this(reason, message, null, null, 0);
  }

  public NovaDataException(Reason reason, String message, Throwable cause) {
    this(reason, message, cause, null, 0);
  }

  public NovaDataException(
      Reason reason, String message, Throwable cause, String sqlState, int errorCode) {
    super(message, cause);
    this.reason = Objects.requireNonNull(reason, "reason");
    this.sqlState = sqlState;
    this.errorCode = errorCode;
  }

  public Reason reason() {
    return reason;
  }

  public String sqlState() {
    return sqlState;
  }

  public int errorCode() {
    return errorCode;
  }
}
