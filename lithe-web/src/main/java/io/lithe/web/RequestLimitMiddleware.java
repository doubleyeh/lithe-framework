package io.lithe.web;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Middleware enforcing a concurrency cap and/or an execution timeout on downstream requests.
 *
 * <p>Excess concurrency fails with {@link LitheWebException.Reason#TOO_MANY_REQUESTS} (HTTP 429)
 * and timed-out requests fail with {@link LitheWebException.Reason#REQUEST_TIMEOUT} (HTTP 504). The
 * timed-out downstream task is cancelled; note that blocking code must observe interruption for
 * cancellation to take effect.
 */
public final class RequestLimitMiddleware implements Middleware, AutoCloseable {

  private final Semaphore permits;
  private final Duration timeout;
  private final ExecutorService executor;

  private RequestLimitMiddleware(Builder builder) {
    this.permits =
        builder.maxConcurrentRequests > 0
            ? new Semaphore(builder.maxConcurrentRequests, true)
            : null;
    this.timeout = builder.timeout;
    this.executor = timeout == null ? null : Executors.newVirtualThreadPerTaskExecutor();
  }

  public static Builder builder() {
    return new Builder();
  }

  @Override
  public void apply(RequestContext request, ResponseContext response, Next next) throws Exception {
    if (permits != null && !permits.tryAcquire()) {
      throw new LitheWebException(
          LitheWebException.Reason.TOO_MANY_REQUESTS, "too many concurrent requests");
    }
    boolean acquired = permits != null;
    try {
      if (timeout == null) {
        next.run();
      } else {
        Future<?> future =
            executor.submit(
                () -> {
                  next.run();
                  return null;
                });
        try {
          future.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException ex) {
          future.cancel(true);
          throw new LitheWebException(
              LitheWebException.Reason.REQUEST_TIMEOUT, "request timed out", ex);
        } catch (ExecutionException ex) {
          Throwable cause = ex.getCause();
          if (cause instanceof Exception exception) throw exception;
          if (cause instanceof Error error) throw error;
          throw new LitheWebException(
              LitheWebException.Reason.REQUEST_TIMEOUT, "request execution failed", cause);
        }
      }
    } finally {
      if (acquired) permits.release();
    }
  }

  /** Returns the number of available concurrency permits, or {@code -1} when unlimited. */
  public int availablePermits() {
    return permits == null ? -1 : permits.availablePermits();
  }

  @Override
  public void close() {
    if (executor != null) executor.shutdownNow();
  }

  /** Builder for {@link RequestLimitMiddleware}. */
  public static final class Builder {
    private int maxConcurrentRequests;
    private Duration timeout;

    private Builder() {}

    /** Caps the number of concurrent downstream requests. */
    public Builder maxConcurrentRequests(int maxConcurrentRequests) {
      if (maxConcurrentRequests < 0) {
        throw new IllegalArgumentException("maxConcurrentRequests must not be negative");
      }
      this.maxConcurrentRequests = maxConcurrentRequests;
      return this;
    }

    /** Sets a per-request execution timeout; zero or negative durations are rejected. */
    public Builder timeout(Duration timeout) {
      if (timeout != null && (timeout.isZero() || timeout.isNegative())) {
        throw new IllegalArgumentException("timeout must be positive");
      }
      this.timeout = timeout;
      return this;
    }

    public RequestLimitMiddleware build() {
      if (maxConcurrentRequests == 0 && timeout == null) {
        throw new IllegalArgumentException("at least one limit must be configured");
      }
      return new RequestLimitMiddleware(this);
    }
  }
}
