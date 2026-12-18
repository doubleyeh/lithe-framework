package io.nova.core;

import io.nova.common.NovaException;

/** Exception raised when application startup fails. */
public class NovaLifecycleException extends NovaException {

  public NovaLifecycleException(String message) {
    super(message);
  }

  public NovaLifecycleException(String message, Throwable cause) {
    super(message, cause);
  }
}
