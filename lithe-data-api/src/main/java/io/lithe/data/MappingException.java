package io.lithe.data;

/** Raised for row/type conversion and mapping failures. */
public class MappingException extends DataAccessException {
  public MappingException(String message) {
    super(message);
  }

  public MappingException(String message, Throwable cause) {
    super(message, cause);
  }
}
