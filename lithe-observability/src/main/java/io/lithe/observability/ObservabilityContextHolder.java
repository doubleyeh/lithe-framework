package io.lithe.observability;

import java.util.Optional;

/** Thread-local request correlation id holder; middleware always clears in finally. */
public final class ObservabilityContextHolder {

  private static final ThreadLocal<String> REQUEST_ID = new ThreadLocal<>();

  private ObservabilityContextHolder() {}

  public static Optional<String> requestId() {
    return Optional.ofNullable(REQUEST_ID.get());
  }

  static void setRequestId(String requestId) {
    if (requestId == null) {
      REQUEST_ID.remove();
    } else {
      REQUEST_ID.set(requestId);
    }
  }

  static void clear() {
    REQUEST_ID.remove();
  }
}
