package io.lithe.data;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Supplier;

/** Executes idempotent operations with bounded retries for transient data failures. */
public final class DataRetry {

  private DataRetry() {}

  public static <T> T execute(RetryPolicy policy, Supplier<T> action) {
    Objects.requireNonNull(policy, "policy");
    Objects.requireNonNull(action, "action");
    int attempt = 1;
    while (true) {
      try {
        return action.get();
      } catch (RuntimeException ex) {
        if (attempt >= policy.maxAttempts() || !policy.retryPredicate().test(ex)) {
          throw ex;
        }
        sleep(policy.delayForAttempt(attempt), ex);
        attempt++;
      }
    }
  }

  public static void execute(RetryPolicy policy, Runnable action) {
    Objects.requireNonNull(action, "action");
    execute(
        policy,
        () -> {
          action.run();
          return null;
        });
  }

  public static <T> T transaction(
      DataAccess dataAccess, RetryPolicy policy, TransactionCallback<T> callback) {
    Objects.requireNonNull(dataAccess, "dataAccess");
    Objects.requireNonNull(callback, "callback");
    return execute(policy, () -> dataAccess.transaction().required(callback));
  }

  private static void sleep(Duration delay, RuntimeException primary) {
    if (delay.isZero()) return;
    try {
      Thread.sleep(delay.toMillis());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      primary.addSuppressed(ex);
      throw primary;
    }
  }
}
