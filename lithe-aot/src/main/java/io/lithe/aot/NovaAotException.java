package io.lithe.aot;

import io.lithe.common.NovaException;

/** Exception raised while loading generated AOT registries. */
public class NovaAotException extends NovaException {
  public NovaAotException(String message) {
    super(message);
  }

  public NovaAotException(String message, Throwable cause) {
    super(message, cause);
  }
}
