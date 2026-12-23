package io.lithe.data;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class DataApiEdgeTest {

  static final class FakeSql implements SqlOperations {
    final List<String> calls = new ArrayList<>();
    GeneratedKeys keys = new GeneratedKeys(List.of(Map.of("id", 1L)));

    @Override
    public <T> Optional<T> queryOne(String sql, RowMapper<T> mapper, Object... params) {
      calls.add("queryOne");
      return Optional.empty();
    }

    @Override
    public <T> Optional<T> queryOne(String sql, RowMapper<T> mapper, List<?> params) {
      calls.add("queryOneList");
      return Optional.empty();
    }

    @Override
    public <T> List<T> query(String sql, RowMapper<T> mapper, Object... params) {
      calls.add("query");
      return List.of();
    }

    @Override
    public <T> List<T> query(String sql, RowMapper<T> mapper, List<?> params) {
      calls.add("queryList");
      return List.of();
    }

    @Override
    public <T> List<T> list(String sql, RowMapper<T> mapper, Object... params) {
      calls.add("list");
      return List.of();
    }

    @Override
    public <T> List<T> list(String sql, RowMapper<T> mapper, List<?> params) {
      calls.add("listList");
      return List.of();
    }

    @Override
    public <T> Optional<T> queryOneNamed(String sql, RowMapper<T> mapper, Map<String, ?> params) {
      calls.add("queryOneNamed");
      return Optional.empty();
    }

    @Override
    public <T> List<T> queryNamed(String sql, RowMapper<T> mapper, Map<String, ?> params) {
      calls.add("queryNamed");
      return List.of();
    }

    @Override
    public <T> Stream<T> stream(String sql, RowMapper<T> mapper, Object... params) {
      calls.add("stream");
      return Stream.empty();
    }

    @Override
    public <T> void forEach(
        String sql,
        RowMapper<T> mapper,
        java.util.function.Consumer<T> consumer,
        Object... params) {
      calls.add("forEach");
    }

    @Override
    public Optional<Object> queryScalar(String sql, Object... params) {
      calls.add("queryScalar");
      return Optional.empty();
    }

    @Override
    public long queryForLong(String sql, Object... params) {
      calls.add("queryForLong");
      return 0;
    }

    @Override
    public int update(String sql, Object... params) {
      calls.add("update");
      return 0;
    }

    @Override
    public int update(String sql, List<?> params) {
      calls.add("updateList");
      return 0;
    }

    @Override
    public int updateNamed(String sql, Map<String, ?> params) {
      calls.add("updateNamed");
      return 0;
    }

    @Override
    public long insert(String sql, Object... params) {
      calls.add("insert");
      return 0;
    }

    @Override
    public long insertNamed(String sql, Map<String, ?> params) {
      calls.add("insertNamed");
      return 0;
    }

    @Override
    public GeneratedKeys insertReturningKeys(String sql, Object... params) {
      calls.add("insertReturningKeys");
      return keys;
    }

    @Override
    public GeneratedKeys insertNamedReturningKeys(String sql, Map<String, ?> params) {
      calls.add("insertNamedReturningKeys");
      return keys;
    }

    @Override
    public int[] batchUpdate(String sql, List<Object[]> batchParams) {
      calls.add("batchUpdate");
      return new int[0];
    }

    @Override
    public int[] batchUpdate(String sql, List<Object[]> batchParams, int batchSize) {
      calls.add("batchUpdateChunk");
      return new int[0];
    }

    @Override
    public void execute(String sql) {
      calls.add("execute");
    }

    @Override
    public SqlOperations withTimeout(Duration timeout) {
      calls.add("withTimeout");
      return this;
    }

    @Override
    public SqlOperations withFetchSize(int fetchSize) {
      calls.add("withFetchSize");
      return this;
    }
  }

  @Test
  void sessionAndAccessDefaultDelegation() throws Exception {
    FakeSql sql = new FakeSql();
    DataSession session =
        new DataSession() {
          public SqlOperations sql() {
            return sql;
          }

          public boolean isActive() {
            return true;
          }
        };
    assertThrows(DataConfigurationException.class, () -> RetryPolicy.builder().maxAttempts(0));
    assertThrows(NullPointerException.class, () -> RetryPolicy.builder().initialDelay(null));
    assertThrows(
        DataConfigurationException.class,
        () -> RetryPolicy.builder().initialDelay(Duration.ofSeconds(-1)));
    assertThrows(NullPointerException.class, () -> RetryPolicy.builder().maxDelay(null));
    assertThrows(
        DataConfigurationException.class,
        () -> RetryPolicy.builder().maxDelay(Duration.ofSeconds(-1)));
    assertThrows(DataConfigurationException.class, () -> RetryPolicy.builder().multiplier(0.5));
    assertThrows(
        DataConfigurationException.class, () -> RetryPolicy.builder().multiplier(Double.NaN));
    assertThrows(
        DataConfigurationException.class,
        () -> RetryPolicy.builder().multiplier(Double.POSITIVE_INFINITY));
    assertThrows(NullPointerException.class, () -> RetryPolicy.builder().retryOn(null));
    assertThrows(
        DataConfigurationException.class,
        () ->
            RetryPolicy.builder()
                .initialDelay(Duration.ofSeconds(2))
                .maxDelay(Duration.ofSeconds(1))
                .build());
    assertTrue(RetryPolicy.isRetryable(new OptimisticLockException("x")));
    assertTrue(RetryPolicy.isRetryable(new DataDeadlockException("x")));
    assertFalse(RetryPolicy.isRetryable(new IllegalStateException("x")));
    RetryPolicy scaled =
        RetryPolicy.builder()
            .maxAttempts(3)
            .initialDelay(Duration.ofMillis(10))
            .maxDelay(Duration.ofMillis(15))
            .build();
    assertEquals(3, scaled.maxAttempts());
    assertEquals(Duration.ofMillis(10), scaled.initialDelay());
    assertEquals(Duration.ofMillis(15), scaled.maxDelay());
    assertEquals(2.0, scaled.multiplier());

    DataAccess access =
        new DataAccess() {
          public SqlOperations sql() {
            return sql;
          }

          public DataTransaction transaction() {
            return null;
          }

          public void close() {}
        };
    RowMapper<Object> mapper = row -> null;
    for (Object target : List.of(session, access)) {
      sql.calls.clear();
      if (target instanceof DataSession s) {
        s.queryOne("q", mapper);
        s.query("q", mapper);
        s.list("q", mapper);
        s.stream("q", mapper).close();
        s.forEach("q", mapper, x -> {});
        s.update("u");
        s.insert("i");
        s.updateNamed("un", Map.of());
        s.insertNamed("in", Map.of());
        s.insertReturningKeys("ik");
        s.batchUpdate("b", List.of());
        s.batchUpdate("b", List.of(), 2);
        s.execute("e");
        s.queryForLong("ql");
        s.queryScalar("qs");
        s.queryOneNamed("qn", mapper, Map.of());
        s.queryNamed("qnm", mapper, Map.of());
        s.withTimeout(Duration.ZERO);
        s.withFetchSize(1);
      } else {
        DataAccess a = (DataAccess) target;
        a.queryOne("q", mapper);
        a.query("q", mapper);
        a.list("q", mapper);
        a.stream("q", mapper).close();
        a.forEach("q", mapper, x -> {});
        a.queryOneNamed("qn", mapper, Map.of());
        a.queryNamed("qnm", mapper, Map.of());
        a.queryScalar("qs");
        a.queryForLong("ql");
        a.update("u");
        a.updateNamed("un", Map.of());
        a.insert("i");
        a.insertNamed("in", Map.of());
        a.insertReturningKeys("ik");
        a.batchUpdate("b", List.of());
        a.batchUpdate("b", List.of(), 2);
        a.execute("e");
        a.withTimeout(Duration.ZERO);
        a.withFetchSize(1);
      }
    }
    assertEquals(19, sql.calls.size());
    assertFalse(session.isReadOnly());
    assertThrows(UnsupportedOperationException.class, () -> session.createSavepoint("x"));
    assertThrows(UnsupportedOperationException.class, () -> session.rollbackToSavepoint("x"));
    assertThrows(UnsupportedOperationException.class, () -> session.releaseSavepoint("x"));

    // batchInsertReturningKeys validation and row accumulation
    assertThrows(
        NullPointerException.class, () -> sql.batchInsertReturningKeys(null, List.of(), 1));
    assertThrows(NullPointerException.class, () -> sql.batchInsertReturningKeys("q", null, 1));
    assertThrows(
        DataConfigurationException.class, () -> sql.batchInsertReturningKeys("q", List.of(), 0));
    GeneratedKeys batch =
        sql.batchInsertReturningKeys("q", List.<Object[]>of(new Object[] {1}, new Object[] {2}), 1);
    assertEquals(2, batch.size());
  }

  @Test
  void transactionDefaultsAndRetryBehaviour() {
    List<TransactionDefinition> seen = new ArrayList<>();
    DataTransaction tx =
        new DataTransaction() {
          @Override
          public <T> T execute(TransactionDefinition definition, TransactionCallback<T> callback) {
            seen.add(definition);
            try {
              return callback.execute(
                  new DataSession() {
                    public SqlOperations sql() {
                      return null;
                    }

                    public boolean isActive() {
                      return true;
                    }
                  });
            } catch (Exception ex) {
              throw new RuntimeException(ex);
            }
          }
        };
    assertEquals("a", tx.required(s -> "a"));
    assertEquals("a", tx.requiresNew(s -> "a"));
    assertEquals("a", tx.nested(s -> "a"));
    assertEquals("a", tx.supports(s -> "a"));
    assertEquals("a", tx.mandatory(s -> "a"));
    assertEquals("a", tx.never(s -> "a"));
    assertEquals("a", tx.execute(TransactionPropagation.REQUIRED, s -> "a"));
    assertEquals(
        "a",
        tx.execute(
            TransactionPropagation.REQUIRED,
            TransactionIsolation.READ_COMMITTED,
            true,
            Duration.ofSeconds(1),
            s -> "a"));
    assertEquals(8, seen.size());

    assertThrows(NullPointerException.class, () -> DataRetry.execute(null, () -> 1));
    assertThrows(
        NullPointerException.class,
        () ->
            DataRetry.execute(RetryPolicy.defaults(), (java.util.function.Supplier<Integer>) null));
    assertThrows(
        NullPointerException.class,
        () -> DataRetry.execute(RetryPolicy.defaults(), (Runnable) null));
    AtomicInteger attempts = new AtomicInteger();
    RetryPolicy policy =
        RetryPolicy.builder()
            .maxAttempts(3)
            .initialDelay(Duration.ZERO)
            .maxDelay(Duration.ZERO)
            .retryOn(ex -> true)
            .build();
    assertEquals(
        "ok",
        DataRetry.execute(
            policy,
            () -> {
              if (attempts.incrementAndGet() < 3) throw new IllegalStateException("retry");
              return "ok";
            }));
    assertEquals(3, attempts.get());
    assertThrows(
        IllegalStateException.class,
        () ->
            DataRetry.execute(
                policy,
                () -> {
                  throw new IllegalStateException("always");
                }));
    RetryPolicy noRetry =
        RetryPolicy.builder()
            .maxAttempts(3)
            .initialDelay(Duration.ZERO)
            .maxDelay(Duration.ZERO)
            .retryOn(ex -> false)
            .build();
    assertThrows(
        IllegalStateException.class,
        () ->
            DataRetry.execute(
                noRetry,
                () -> {
                  throw new IllegalStateException("no");
                }));
    AtomicInteger ran = new AtomicInteger();
    DataRetry.execute(RetryPolicy.defaults(), ran::incrementAndGet);
    assertEquals(1, ran.get());

    assertThrows(DataConfigurationException.class, () -> RetryPolicy.builder().maxAttempts(0));
    assertThrows(NullPointerException.class, () -> RetryPolicy.builder().initialDelay(null));
    assertThrows(
        DataConfigurationException.class,
        () -> RetryPolicy.builder().initialDelay(Duration.ofSeconds(-1)));
    assertThrows(NullPointerException.class, () -> RetryPolicy.builder().maxDelay(null));
    assertThrows(
        DataConfigurationException.class,
        () -> RetryPolicy.builder().maxDelay(Duration.ofSeconds(-1)));
    assertThrows(DataConfigurationException.class, () -> RetryPolicy.builder().multiplier(0.5));
    assertThrows(
        DataConfigurationException.class, () -> RetryPolicy.builder().multiplier(Double.NaN));
    assertThrows(
        DataConfigurationException.class,
        () -> RetryPolicy.builder().multiplier(Double.POSITIVE_INFINITY));
    assertThrows(NullPointerException.class, () -> RetryPolicy.builder().retryOn(null));
    assertThrows(
        DataConfigurationException.class,
        () ->
            RetryPolicy.builder()
                .initialDelay(Duration.ofSeconds(2))
                .maxDelay(Duration.ofSeconds(1))
                .build());
    assertTrue(RetryPolicy.isRetryable(new OptimisticLockException("x")));
    assertTrue(RetryPolicy.isRetryable(new DataDeadlockException("x")));
    assertFalse(RetryPolicy.isRetryable(new IllegalStateException("x")));
    RetryPolicy scaled =
        RetryPolicy.builder()
            .maxAttempts(3)
            .initialDelay(Duration.ofMillis(10))
            .maxDelay(Duration.ofMillis(15))
            .build();
    assertEquals(3, scaled.maxAttempts());
    assertEquals(Duration.ofMillis(10), scaled.initialDelay());
    assertEquals(Duration.ofMillis(15), scaled.maxDelay());
    assertEquals(2.0, scaled.multiplier());

    DataAccess access =
        new DataAccess() {
          public SqlOperations sql() {
            return null;
          }

          public DataTransaction transaction() {
            return tx;
          }

          public void close() {}
        };
    assertEquals("tx", DataRetry.transaction(access, RetryPolicy.defaults(), s -> "tx"));
    assertThrows(
        NullPointerException.class,
        () -> DataRetry.transaction(null, RetryPolicy.defaults(), s -> "x"));
    assertThrows(
        NullPointerException.class,
        () -> DataRetry.transaction(access, RetryPolicy.defaults(), null));
  }

  @Test
  void generatedKeysAndSqlEventEdges() {
    assertThrows(NullPointerException.class, () -> new GeneratedKeys(null));
    GeneratedKeys empty = new GeneratedKeys(List.of());
    assertTrue(empty.isEmpty());
    assertEquals(Optional.empty(), empty.optionalSingleKey());
    assertThrows(DataAccessException.class, empty::singleKey);
    assertEquals(
        Optional.of(42L), new GeneratedKeys(List.of(Map.of("id", 42))).optionalSingleKey());
    assertEquals(
        Optional.of(42L), new GeneratedKeys(List.of(Map.of("id", "42"))).optionalSingleKey());
    java.util.Map<String, Object> withNull = new java.util.HashMap<>();
    withNull.put("id", null);
    assertEquals(Optional.empty(), new GeneratedKeys(List.of(withNull)).optionalSingleKey());
    assertThrows(
        DataAccessException.class,
        () -> new GeneratedKeys(List.of(Map.of("id", "x"))).optionalSingleKey());
    assertThrows(
        DataAccessException.class,
        () -> new GeneratedKeys(List.of(Map.of("a", 1), Map.of("b", 2))).optionalSingleKey());
    assertThrows(
        DataAccessException.class,
        () -> new GeneratedKeys(List.of(Map.of("a", 1, "b", 2))).optionalSingleKey());

    SqlEvent event = new SqlEvent("sql", Duration.ZERO, true);
    assertEquals(List.of(), event.parameters());
    SqlEvent withParams = new SqlEvent("sql", Duration.ZERO, false, new ArrayList<>(List.of(1, 2)));
    assertEquals(List.of(1, 2), withParams.parameters());
    assertThrows(UnsupportedOperationException.class, () -> withParams.parameters().add(3));
    assertEquals(List.of(), new SqlEvent("sql", Duration.ZERO, true, null).parameters());
    assertThrows(
        IllegalArgumentException.class,
        () -> new SqlEvent("sql", Duration.ZERO, true, List.of(), -1));
  }
}
