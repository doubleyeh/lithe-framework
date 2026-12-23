package io.lithe.data.pool;

import java.time.Duration;
import java.util.Objects;

public record PoolConfig(
    int maxSize,
    Duration borrowTimeout,
    Duration validationTimeout,
    Duration leakDetectionThreshold,
    Duration idleEvictionInterval,
    Duration maxIdleTime) {

  public PoolConfig {
    if (maxSize < 1) throw new IllegalArgumentException("maxSize must be >= 1");
    Objects.requireNonNull(borrowTimeout, "borrowTimeout");
    Objects.requireNonNull(validationTimeout, "validationTimeout");
    if (borrowTimeout.isNegative())
      throw new IllegalArgumentException("borrowTimeout must not be negative");
    if (validationTimeout.isNegative()) {
      throw new IllegalArgumentException("validationTimeout must not be negative");
    }
    requireNonNegative(leakDetectionThreshold, "leakDetectionThreshold");
    requireNonNegative(idleEvictionInterval, "idleEvictionInterval");
    requireNonNegative(maxIdleTime, "maxIdleTime");
  }

  /** Backward-compatible constructor; maintenance features disabled. */
  public PoolConfig(int maxSize, Duration borrowTimeout, Duration validationTimeout) {
    this(
        maxSize,
        borrowTimeout,
        validationTimeout,
        Duration.ZERO,
        Duration.ZERO,
        Duration.ofMinutes(30));
  }

  private static void requireNonNegative(Duration value, String name) {
    Objects.requireNonNull(value, name);
    if (value.isNegative()) throw new IllegalArgumentException(name + " must not be negative");
  }

  public static PoolConfig defaults() {
    return new PoolConfig(10, Duration.ofSeconds(5), Duration.ofSeconds(1));
  }

  public static PoolConfig of(int maxSize) {
    return new PoolConfig(maxSize, Duration.ofSeconds(5), Duration.ofSeconds(1));
  }

  /** Enables leak detection and idle eviction with the given settings. */
  public static PoolConfig withMaintenance(
      int maxSize,
      Duration borrowTimeout,
      Duration validationTimeout,
      Duration leakDetectionThreshold,
      Duration idleEvictionInterval,
      Duration maxIdleTime) {
    return new PoolConfig(
        maxSize,
        borrowTimeout,
        validationTimeout,
        leakDetectionThreshold,
        idleEvictionInterval,
        maxIdleTime);
  }
}
