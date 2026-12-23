package io.lithe.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RetryTest {

  @Test
  void policyValidatesAndComputesCappedBackoff() {
    RetryPolicy policy =
        RetryPolicy.builder()
            .maxAttempts(4)
            .initialDelay(Duration.ofMillis(20))
            .maxDelay(Duration.ofMillis(50))
            .multiplier(2.0)
            .build();
    assertEquals(4, policy.maxAttempts());
    assertEquals(Duration.ofMillis(20), policy.delayForAttempt(1));
    assertEquals(Duration.ofMillis(40), policy.delayForAttempt(2));
    assertEquals(Duration.ofMillis(50), policy.delayForAttempt(3));
    assertThrows(DataConfigurationException.class, () -> RetryPolicy.builder().maxAttempts(0));
    assertThrows(
        DataConfigurationException.class,
        () ->
            RetryPolicy.builder()
                .initialDelay(Duration.ofMillis(100))
                .maxDelay(Duration.ofMillis(10))
                .build());
    assertThrows(DataConfigurationException.class, () -> RetryPolicy.builder().multiplier(0.5));
    assertTrue(RetryPolicy.isRetryable(new OptimisticLockException("conflict")));
    assertTrue(RetryPolicy.isRetryable(new DataDeadlockException("deadlock")));
    assertFalse(RetryPolicy.isRetryable(new PersistenceException("other")));
  }

  @Test
  void executeRetriesRetryableFailuresUntilSuccess() {
    RetryPolicy policy =
        RetryPolicy.builder()
            .maxAttempts(4)
            .initialDelay(Duration.ZERO)
            .maxDelay(Duration.ZERO)
            .build();
    AtomicInteger attempts = new AtomicInteger();
    String result =
        DataRetry.execute(
            policy,
            () -> {
              if (attempts.incrementAndGet() < 3) {
                throw new DataDeadlockException("deadlock");
              }
              return "ok";
            });
    assertEquals("ok", result);
    assertEquals(3, attempts.get());
  }

  @Test
  void executeStopsOnNonRetryableAndAtMaxAttempts() {
    RetryPolicy policy =
        RetryPolicy.builder()
            .maxAttempts(2)
            .initialDelay(Duration.ZERO)
            .maxDelay(Duration.ZERO)
            .build();
    AtomicInteger attempts = new AtomicInteger();
    assertThrows(
        SqlExecutionException.class,
        () ->
            DataRetry.execute(
                policy,
                () -> {
                  attempts.incrementAndGet();
                  throw new SqlExecutionException("syntax");
                }));
    assertEquals(1, attempts.get());

    AtomicInteger optimisticAttempts = new AtomicInteger();
    OptimisticLockException failure =
        assertThrows(
            OptimisticLockException.class,
            () ->
                DataRetry.execute(
                    policy,
                    () -> {
                      optimisticAttempts.incrementAndGet();
                      throw new OptimisticLockException("conflict");
                    }));
    assertEquals("conflict", failure.getMessage());
    assertEquals(2, optimisticAttempts.get());
  }

  @Test
  void customPredicateControlsRetries() {
    RetryPolicy policy =
        RetryPolicy.builder()
            .maxAttempts(2)
            .initialDelay(Duration.ZERO)
            .maxDelay(Duration.ZERO)
            .retryOn(ex -> ex instanceof IllegalStateException)
            .build();
    AtomicInteger attempts = new AtomicInteger();
    assertEquals(
        "done",
        DataRetry.execute(
            policy,
            () -> {
              if (attempts.incrementAndGet() == 1) throw new IllegalStateException("transient");
              return "done";
            }));
    assertEquals(2, attempts.get());
    assertFalse(policy.retryPredicate().test(new OptimisticLockException("x")));
  }
}
