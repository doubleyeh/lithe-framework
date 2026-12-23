package io.lithe.data;

import io.lithe.common.NovaException;
import java.util.Objects;

/** Base exception for all NOVA Data failures; never exposes SQLException as a declared type. */
public class DataAccessException extends NovaException {

  private final String sqlState;
  private final int vendorCode;

  public DataAccessException(String message) {
    this(message, null, null, 0);
  }

  public DataAccessException(String message, Throwable cause) {
    this(message, cause, null, 0);
  }

  public DataAccessException(String message, Throwable cause, String sqlState, int vendorCode) {
    super(Objects.requireNonNull(message, "message"), cause);
    this.sqlState = sqlState;
    this.vendorCode = vendorCode;
  }

  /** SQLState when available, otherwise null. */
  public String sqlState() {
    return sqlState;
  }

  /** Vendor-specific error code when available, otherwise 0. */
  public int vendorCode() {
    return vendorCode;
  }
}
