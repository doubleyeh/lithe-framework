package io.nova.data.pool;

import java.time.Duration;
import java.util.Objects;

public record PoolConfig(int maxSize, Duration borrowTimeout, Duration validationTimeout) {

  public PoolConfig {
    if (maxSize < 1) throw new IllegalArgumentException("maxSize must be >= 1");
    Objects.requireNonNull(borrowTimeout, "borrowTimeout");
    Objects.requireNonNull(validationTimeout, "validationTimeout");
    if (borrowTimeout.isNegative())
      throw new IllegalArgumentException("borrowTimeout must not be negative");
    if (validationTimeout.isNegative()) {
      throw new IllegalArgumentException("validationTimeout must not be negative");
    }
  }

  public static PoolConfig defaults() {
    return new PoolConfig(10, Duration.ofSeconds(5), Duration.ofSeconds(1));
  }

  public static PoolConfig of(int maxSize) {
    return new PoolConfig(maxSize, Duration.ofSeconds(5), Duration.ofSeconds(1));
  }
}
