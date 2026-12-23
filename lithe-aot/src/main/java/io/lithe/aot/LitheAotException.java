package io.lithe.aot;

import io.lithe.common.LitheException;

/** Exception raised while loading generated AOT registries. */
public class LitheAotException extends LitheException {
  public LitheAotException(String message) {
    super(message);
  }

  public LitheAotException(String message, Throwable cause) {
    super(message, cause);
  }
}
