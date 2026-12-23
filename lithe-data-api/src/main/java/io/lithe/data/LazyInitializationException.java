package io.lithe.data;

/** Raised when lazy association access occurs after PersistenceContext closure. */
public class LazyInitializationException extends PersistenceException {
  public LazyInitializationException(String message) {
    super(message);
  }
}
