package io.lithe.core;

import io.lithe.common.LitheException;

/** Exception raised when application startup fails. */
public class LitheLifecycleException extends LitheException {

  public LitheLifecycleException(String message) {
    super(message);
  }

  public LitheLifecycleException(String message, Throwable cause) {
    super(message, cause);
  }
}
