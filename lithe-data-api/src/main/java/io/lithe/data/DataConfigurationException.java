package io.lithe.data;

/** Raised for invalid LITHE Data configuration such as missing DataSource. */
public class DataConfigurationException extends DataAccessException {
  public DataConfigurationException(String message) {
    super(message);
  }

  public DataConfigurationException(String message, Throwable cause) {
    super(message, cause);
  }
}
