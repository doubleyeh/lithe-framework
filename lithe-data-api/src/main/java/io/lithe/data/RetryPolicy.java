package io.lithe.data;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Predicate;

/** Immutable retry policy for transient optimistic-lock and deadlock failures. */
public final class RetryPolicy {

  private final int maxAttempts;
  private final Duration initialDelay;
  private final Duration maxDelay;
  private final double multiplier;
  private final Predicate<? super Throwable> retryPredicate;

  private RetryPolicy(Builder builder) {
    this.maxAttempts = builder.maxAttempts;
    this.initialDelay = Objects.requireNonNull(builder.initialDelay, "initialDelay");
    this.maxDelay = Objects.requireNonNull(builder.maxDelay, "maxDelay");
    this.multiplier = builder.multiplier;
    this.retryPredicate = Objects.requireNonNull(builder.retryPredicate, "retryPredicate");
  }

  public static RetryPolicy defaults() {
    return builder().build();
  }

  public static Builder builder() {
    return new Builder();
  }

  /** Default predicate: optimistic lock conflicts and database deadlocks. */
  public static boolean isRetryable(Throwable failure) {
    return failure instanceof OptimisticLockException || failure instanceof DataDeadlockException;
  }

  public int maxAttempts() {
    return maxAttempts;
  }

  public Duration initialDelay() {
    return initialDelay;
  }

  public Duration maxDelay() {
    return maxDelay;
  }

  public double multiplier() {
    return multiplier;
  }

  public Predicate<? super Throwable> retryPredicate() {
    return retryPredicate;
  }

  Duration delayForAttempt(int retryNumber) {
    double millis = initialDelay.toMillis() * Math.pow(multiplier, Math.max(0, retryNumber - 1));
    long capped = Math.min(maxDelay.toMillis(), (long) Math.max(0, millis));
    return Duration.ofMillis(capped);
  }

  public static final class Builder {
    private int maxAttempts = 3;
    private Duration initialDelay = Duration.ofMillis(10);
    private Duration maxDelay = Duration.ofSeconds(1);
    private double multiplier = 2.0;
    private Predicate<? super Throwable> retryPredicate = RetryPolicy::isRetryable;

    private Builder() {}

    public Builder maxAttempts(int maxAttempts) {
      if (maxAttempts < 1) {
        throw new DataConfigurationException("maxAttempts must be at least 1");
      }
      this.maxAttempts = maxAttempts;
      return this;
    }

    public Builder initialDelay(Duration initialDelay) {
      Objects.requireNonNull(initialDelay, "initialDelay");
      if (initialDelay.isNegative()) {
        throw new DataConfigurationException("initialDelay must not be negative");
      }
      this.initialDelay = initialDelay;
      return this;
    }

    public Builder maxDelay(Duration maxDelay) {
      Objects.requireNonNull(maxDelay, "maxDelay");
      if (maxDelay.isNegative()) {
        throw new DataConfigurationException("maxDelay must not be negative");
      }
      this.maxDelay = maxDelay;
      return this;
    }

    public Builder multiplier(double multiplier) {
      if (!(multiplier >= 1.0) || Double.isNaN(multiplier) || Double.isInfinite(multiplier)) {
        throw new DataConfigurationException("multiplier must be finite and at least 1.0");
      }
      this.multiplier = multiplier;
      return this;
    }

    public Builder retryOn(Predicate<? super Throwable> retryPredicate) {
      this.retryPredicate = Objects.requireNonNull(retryPredicate, "retryPredicate");
      return this;
    }

    public RetryPolicy build() {
      if (maxDelay.compareTo(initialDelay) < 0) {
        throw new DataConfigurationException("maxDelay must not be less than initialDelay");
      }
      return new RetryPolicy(this);
    }
  }
}
