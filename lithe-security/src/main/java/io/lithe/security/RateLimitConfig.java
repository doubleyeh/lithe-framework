package io.lithe.security;

import java.time.Duration;
import java.util.Objects;

/** Immutable fixed-window rate limit configuration. */
public record RateLimitConfig(int maxRequests, Duration window) {

  public RateLimitConfig {
    if (maxRequests <= 0) {
      throw new IllegalArgumentException("maxRequests must be greater than 0");
    }
    Objects.requireNonNull(window, "window");
    if (window.isZero() || window.isNegative()) {
      throw new IllegalArgumentException("window must be greater than 0");
    }
  }
}
