package io.lithe.data;

/** Raised when a requested entity does not exist. */
public class EntityNotFoundException extends DataAccessException {
  public EntityNotFoundException(String message) {
    super(message);
  }
}
