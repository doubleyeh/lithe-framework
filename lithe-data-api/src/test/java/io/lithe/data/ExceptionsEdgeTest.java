package io.lithe.data;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ExceptionsEdgeTest {

  @Test
  void allExceptionConstructorsExposeMetadata() {
    RuntimeException cause = new RuntimeException("cause");
    DataAccessException base = new DataAccessException("m", cause, "23000", 1062);
    assertEquals("23000", base.sqlState());
    assertEquals(1062, base.vendorCode());
    assertEquals("m", base.getMessage());
    assertSame(cause, base.getCause());
    assertEquals(null, new DataAccessException("m").sqlState());
    assertEquals(0, new DataAccessException("m", cause).vendorCode());
    assertThrows(NullPointerException.class, () -> new DataAccessException(null));

    assertEquals("m", new QueryException("m").getMessage());
    assertSame(cause, new QueryException("m", cause).getCause());
    assertEquals("m", new DataIntegrityException("m").getMessage());
    assertEquals("23000", new DataIntegrityException("m", cause, "23000", 1).sqlState());
    assertEquals(2, new DataConstraintViolationException("m", cause, "23000", 2).vendorCode());
    assertEquals("m", new SqlExecutionException("m").getMessage());
    assertSame(cause, new SqlExecutionException("m", cause).getCause());
    assertEquals(3, new SqlExecutionException("m", cause, "S", 3).vendorCode());
    assertEquals("m", new DataDeadlockException("m").getMessage());
    assertSame(cause, new DataDeadlockException("m", cause).getCause());
    assertEquals(4, new DataDeadlockException("m", cause, "S", 4).vendorCode());
    assertEquals("m", new DataConfigurationException("m").getMessage());
    assertSame(cause, new DataConfigurationException("m", cause).getCause());
    assertEquals("m", new PersistenceException("m").getMessage());
    assertSame(cause, new PersistenceException("m", cause).getCause());
    assertEquals(5, new DataResourceException("m", cause, "S", 5).vendorCode());
    assertEquals("m", new OptimisticLockException("m").getMessage());
    assertSame(cause, new OptimisticLockException("m", cause).getCause());
    assertEquals("m", new MappingException("m").getMessage());
    assertSame(cause, new MappingException("m", cause).getCause());
    assertEquals("m", new LazyInitializationException("m").getMessage());
    assertEquals(6, new TransactionException("m", cause, "S", 6).vendorCode());
    assertSame(cause, new TransactionException("m", cause).getCause());
    assertEquals("m", new TransactionException("m").getMessage());
  }

  @Test
  void transactionDefinitionValidationAndAccessors() {
    TransactionDefinition def = TransactionDefinition.defaultRequired();
    assertEquals(TransactionPropagation.REQUIRED, def.propagation());
    assertEquals(TransactionIsolation.DEFAULT, def.isolation());
    assertFalse(def.readOnly());
    assertNull(def.timeout());
    assertEquals(
        TransactionPropagation.NEVER,
        TransactionDefinition.of(TransactionPropagation.NEVER).propagation());

    TransactionDefinition custom =
        TransactionDefinition.builder()
            .propagation(TransactionPropagation.NESTED)
            .isolation(TransactionIsolation.SERIALIZABLE)
            .readOnly(true)
            .timeout(Duration.ofSeconds(3))
            .build();
    assertEquals(TransactionPropagation.NESTED, custom.propagation());
    assertEquals(TransactionIsolation.SERIALIZABLE, custom.isolation());
    assertTrue(custom.readOnly());
    assertEquals(Duration.ofSeconds(3), custom.timeout());
    assertThrows(
        NullPointerException.class, () -> TransactionDefinition.builder().propagation(null));
    assertThrows(NullPointerException.class, () -> TransactionDefinition.builder().isolation(null));
    assertThrows(
        DataConfigurationException.class,
        () -> TransactionDefinition.builder().timeout(Duration.ZERO).build());
    assertThrows(
        DataConfigurationException.class,
        () -> TransactionDefinition.builder().timeout(Duration.ofSeconds(-1)).build());
  }

  @Test
  void retryDelayAndInterruptionBranches() {
    AtomicInteger attempts = new AtomicInteger();
    RetryPolicy policy =
        RetryPolicy.builder()
            .maxAttempts(2)
            .initialDelay(Duration.ofMillis(1))
            .maxDelay(Duration.ofMillis(5))
            .build();
    assertEquals(
        "ok",
        DataRetry.execute(
            policy,
            () -> {
              if (attempts.incrementAndGet() == 1) throw new OptimisticLockException("retry");
              return "ok";
            }));
    assertEquals(2, attempts.get());

    Thread.currentThread().interrupt();
    try {
      OptimisticLockException ex =
          assertThrows(
              OptimisticLockException.class,
              () ->
                  DataRetry.execute(
                      policy,
                      () -> {
                        throw new OptimisticLockException("fail");
                      }));
      assertEquals(1, ex.getSuppressed().length);
    } finally {
      Thread.interrupted();
    }
  }
}
