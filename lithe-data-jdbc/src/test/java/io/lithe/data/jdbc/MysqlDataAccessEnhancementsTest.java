package io.lithe.data.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.DataAccess;
import io.lithe.data.DataDeadlockException;
import io.lithe.data.DataRetry;
import io.lithe.data.DataTimeoutException;
import io.lithe.data.GeneratedKeys;
import io.lithe.data.OptimisticLockException;
import io.lithe.data.RetryPolicy;
import io.lithe.data.SqlEvent;
import io.lithe.data.TransactionDefinition;
import io.lithe.data.TransactionException;
import io.lithe.data.dialect.mysql.MySqlDataSources;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MysqlDataAccessEnhancementsTest {

  private String url;
  private String user;
  private String password;
  private String table;
  private DataAccess data;
  private final List<SqlEvent> events = new ArrayList<>();

  @BeforeEach
  void setUp() {
    url = System.getenv("LITHE_TEST_MYSQL_URL");
    user = System.getenv("LITHE_TEST_MYSQL_USER");
    password = System.getenv("LITHE_TEST_MYSQL_PASSWORD");
    Assumptions.assumeTrue(
        url != null && !url.isBlank() && user != null, "LITHE_TEST_MYSQL_* not configured");
    table = "tx_enh_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    data =
        JdbcDataAccess.builder(MySqlDataSources.create(url, user, password == null ? "" : password))
            .sqlListener(events::add)
            .build();
    data.sql()
        .execute(
            "CREATE TABLE " + table + " (id INT PRIMARY KEY, value INT NOT NULL) ENGINE=InnoDB");
  }

  @AfterEach
  void tearDown() {
    if (data != null) {
      try {
        data.sql().execute("DROP TABLE IF EXISTS " + table);
      } catch (RuntimeException ignored) {
        // ignored
      }
      data.close();
    }
  }

  private long count() {
    return data.sql().queryForLong("SELECT COUNT(*) FROM " + table);
  }

  private void insert(DataAccess access, int id, int value) {
    access.sql().update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", id, value);
  }

  @Test
  void nestedTransactionRollsBackToSavepointAndOuterCommitPersists() {
    data.transaction()
        .required(
            session -> {
              session.sql().update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 1, 10);
              assertThrows(
                  IllegalStateException.class,
                  () ->
                      data.transaction()
                          .nested(
                              nested -> {
                                nested
                                    .sql()
                                    .update(
                                        "INSERT INTO " + table + " (id, value) VALUES (?, ?)",
                                        2,
                                        20);
                                assertEquals(
                                    2, nested.sql().queryForLong("SELECT COUNT(*) FROM " + table));
                                throw new IllegalStateException("rollback nested");
                              }));
              assertEquals(1, session.sql().queryForLong("SELECT COUNT(*) FROM " + table));
              session.sql().update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 3, 30);
              return null;
            });
    List<Integer> ids =
        data.sql()
            .query("SELECT id FROM " + table + " ORDER BY id", row -> row.get(1, Integer.class));
    assertEquals(List.of(1, 3), ids);
  }

  @Test
  void explicitSavepointsValidateNamesAndSupportRollbackAndRelease() {
    data.transaction()
        .required(
            session -> {
              session.sql().update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 1, 10);
              session.createSavepoint("sp1");
              session.sql().update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 2, 20);
              assertThrows(TransactionException.class, () -> session.createSavepoint("sp1"));
              assertThrows(TransactionException.class, () -> session.createSavepoint(" "));
              assertEquals(2, session.sql().queryForLong("SELECT COUNT(*) FROM " + table));
              session.rollbackToSavepoint("sp1");
              assertEquals(1, session.sql().queryForLong("SELECT COUNT(*) FROM " + table));
              session.releaseSavepoint("sp1");
              assertThrows(
                  TransactionException.class, () -> session.rollbackToSavepoint("missing"));
              assertThrows(TransactionException.class, () -> session.releaseSavepoint("sp1"));
              session.sql().update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 3, 30);
              return null;
            });
    assertEquals(2, count());
  }

  @Test
  void propagationMatrixUsesRealTransactions() {
    assertThrows(TransactionException.class, () -> data.transaction().mandatory(session -> null));
    assertThrows(
        TransactionException.class,
        () ->
            data.transaction()
                .required(
                    outer -> {
                      data.transaction().never(inner -> null);
                      return null;
                    }));

    data.transaction()
        .required(
            session -> {
              session.sql().update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 1, 1);
              return null;
            });
    data.transaction()
        .supports(
            session -> {
              session.sql().update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 2, 2);
              return null;
            });
    assertEquals(2, count());

    assertThrows(
        IllegalStateException.class,
        () ->
            data.transaction()
                .required(
                    outer -> {
                      outer
                          .sql()
                          .update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 3, 3);
                      data.transaction()
                          .requiresNew(
                              inner -> {
                                inner
                                    .sql()
                                    .update(
                                        "INSERT INTO " + table + " (id, value) VALUES (?, ?)",
                                        4,
                                        4);
                                return null;
                              });
                      assertEquals(4, outer.sql().queryForLong("SELECT COUNT(*) FROM " + table));
                      throw new IllegalStateException("outer rollback");
                    }));
    List<Integer> ids =
        data.sql()
            .query("SELECT id FROM " + table + " ORDER BY id", row -> row.get(1, Integer.class));
    assertEquals(List.of(1, 2, 4), ids);

    Integer mandatoryResult =
        data.transaction()
            .required(
                outer -> {
                  outer.sql().update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 5, 5);
                  return data.transaction()
                      .mandatory(
                          inner -> {
                            inner
                                .sql()
                                .update(
                                    "INSERT INTO " + table + " (id, value) VALUES (?, ?)", 6, 6);
                            return 7;
                          });
                });
    assertEquals(7, mandatoryResult);
    assertEquals(5, count());
    assertThrows(
        TransactionException.class,
        () -> data.transaction().mandatory(session -> session.sql().queryForLong("SELECT 1")));
  }

  @Test
  void readOnlyTransactionsAllowQueriesAndRejectWrites() {
    data.transaction()
        .execute(
            TransactionDefinition.builder().readOnly(true).build(),
            session -> {
              assertTrue(session.isReadOnly());
              assertEquals(0, session.sql().queryForLong("SELECT COUNT(*) FROM " + table));
              TransactionException failure =
                  assertThrows(
                      TransactionException.class,
                      () ->
                          session
                              .sql()
                              .update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 1, 1));
              assertTrue(failure.getMessage().contains("read-only"));
              return null;
            });
    assertEquals(0, count());
    Boolean readOnly = data.transaction().required(s -> s.isReadOnly());
    assertFalse(readOnly);
  }

  @Test
  void millisecondTimeoutCancelsSlowStatementAndIsTranslated() {
    long start = System.nanoTime();
    assertThrows(
        DataTimeoutException.class,
        () -> data.sql().withTimeout(Duration.ofMillis(150)).queryScalar("SELECT SLEEP(3)"));
    long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    assertTrue(
        elapsedMillis < 2500, "expected cancellation well before SLEEP finished: " + elapsedMillis);
  }

  @Test
  void deadlockIsTranslatedToDeadlockExceptionAndRemainsRetryable() throws Exception {
    data.sql().update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 1, 0);
    data.sql().update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 2, 0);
    CountDownLatch bothLocked = new CountDownLatch(2);
    CountDownLatch proceed = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      List<Future<Throwable>> futures = new ArrayList<>();
      for (int[] ids : new int[][] {{1, 2}, {2, 1}}) {
        futures.add(
            executor.submit(
                () -> {
                  try {
                    data.transaction()
                        .execute(
                            TransactionDefinition.builder().timeout(Duration.ofSeconds(5)).build(),
                            session -> {
                              session
                                  .sql()
                                  .update(
                                      "UPDATE " + table + " SET value = value + 1 WHERE id = ?",
                                      ids[0]);
                              bothLocked.countDown();
                              assertTrue(bothLocked.await(5, TimeUnit.SECONDS));
                              proceed.await(5, TimeUnit.SECONDS);
                              session
                                  .sql()
                                  .update(
                                      "UPDATE " + table + " SET value = value + 1 WHERE id = ?",
                                      ids[1]);
                              return null;
                            });
                    return null;
                  } catch (Throwable failure) {
                    return failure;
                  }
                }));
      }
      assertTrue(bothLocked.await(5, TimeUnit.SECONDS));
      proceed.countDown();
      Throwable first = futures.get(0).get(10, TimeUnit.SECONDS);
      Throwable second = futures.get(1).get(10, TimeUnit.SECONDS);
      assertTrue(
          (first instanceof DataDeadlockException) ^ (second instanceof DataDeadlockException),
          "expected exactly one deadlock failure, got: " + first + " / " + second);
      Throwable deadlock = first instanceof DataDeadlockException ? first : second;
      assertEquals("40001", ((DataDeadlockException) deadlock).sqlState());
      assertEquals(1213, ((DataDeadlockException) deadlock).vendorCode());
      assertTrue(RetryPolicy.isRetryable(deadlock));
    } finally {
      executor.shutdownNow();
      executor.awaitTermination(5, TimeUnit.SECONDS);
    }
  }

  @Test
  void batchInsertReturningKeysPreservesRowOrderAndListenerMetadata() {
    String batchTable = table + "_batch";
    data.sql()
        .execute(
            "CREATE TABLE "
                + batchTable
                + " (id BIGINT AUTO_INCREMENT PRIMARY KEY, value INT NOT NULL)");
    try {
      events.clear();
      List<Object[]> params = new ArrayList<>();
      for (int i = 0; i < 5; i++) params.add(new Object[] {i * 10});
      GeneratedKeys keys =
          data.sql()
              .batchInsertReturningKeys(
                  "INSERT INTO " + batchTable + " (value) VALUES (?)", params, 2);
      assertEquals(5, keys.size());
      long previous = 0;
      for (int i = 0; i < 5; i++) {
        long id = ((Number) keys.rows().get(i).values().iterator().next()).longValue();
        assertTrue(id > previous);
        previous = id;
        int value =
            data.sql()
                .queryOne(
                    "SELECT value FROM " + batchTable + " WHERE id = ?",
                    row -> row.get(1, Integer.class),
                    id)
                .orElseThrow();
        assertEquals(i * 10, value);
      }
      SqlEvent batchEvent =
          events.stream()
              .filter(e -> e.sql().startsWith("INSERT INTO " + batchTable))
              .findFirst()
              .orElseThrow();
      assertTrue(batchEvent.success());
      assertEquals(2, batchEvent.batchSize());
      assertNotNull(batchEvent.parameters());
      assertEquals(2, batchEvent.parameters().size());
      assertEquals(0, batchEvent.parameters().get(0));
      assertEquals(10, batchEvent.parameters().get(1));
      assertFalse(batchEvent.duration().isNegative());
    } finally {
      data.sql().execute("DROP TABLE IF EXISTS " + batchTable);
    }
  }

  @Test
  void commitFailureRollsBackAndAlwaysClosesConnection() throws Exception {
    DataSource delegate = MySqlDataSources.create(url, user, password == null ? "" : password);
    AtomicInteger closes = new AtomicInteger();
    AtomicInteger rollbacks = new AtomicInteger();
    java.util.function.Function<Connection, Connection> wrap =
        raw ->
            (Connection)
                Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[] {Connection.class},
                    (proxy, method, args) -> {
                      if (method.getName().equals("commit")) {
                        throw new SQLException("commit boom", "08000");
                      }
                      if (method.getName().equals("rollback")
                          && (args == null || args.length == 0)) {
                        rollbacks.incrementAndGet();
                      }
                      if (method.getName().equals("close")) {
                        closes.incrementAndGet();
                      }
                      try {
                        return method.invoke(raw, args);
                      } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getTargetException();
                      }
                    });
    DataSource failing =
        (DataSource)
            Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class<?>[] {DataSource.class},
                (proxy, method, args) -> {
                  if (method.getName().equals("getConnection")) {
                    return method.getParameterCount() == 0
                        ? wrap.apply(delegate.getConnection())
                        : wrap.apply(delegate.getConnection((String) args[0], (String) args[1]));
                  }
                  if (method.getName().equals("unwrap")) return null;
                  if (method.getName().equals("isWrapperFor")) return false;
                  if (method.getReturnType().equals(int.class)) return 0;
                  if (method.getReturnType().equals(boolean.class)) return false;
                  return null;
                });
    try (DataAccess failingAccess = JdbcDataAccess.builder(failing).build()) {
      assertThrows(
          TransactionException.class,
          () ->
              failingAccess
                  .transaction()
                  .required(
                      session -> {
                        session
                            .sql()
                            .update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 99, 99);
                        return null;
                      }));
      assertTrue(closes.get() >= 1, "connection must be closed after commit failure");
      assertTrue(rollbacks.get() >= 1, "rollback must be attempted after commit failure");
    }
    assertEquals(0L, count(), "insert must be rolled back when commit fails");
  }

  @Test
  void retryTransactionRetriesOptimisticConflictAndCommitsOnce() {
    AtomicInteger attempts = new AtomicInteger();
    RetryPolicy policy =
        RetryPolicy.builder()
            .maxAttempts(3)
            .initialDelay(Duration.ofMillis(1))
            .maxDelay(Duration.ofMillis(5))
            .build();
    Integer result =
        DataRetry.transaction(
            data,
            policy,
            session -> {
              int attempt = attempts.incrementAndGet();
              if (attempt < 3) throw new OptimisticLockException("simulated conflict");
              session.sql().update("INSERT INTO " + table + " (id, value) VALUES (?, ?)", 9, 99);
              return attempt;
            });
    assertEquals(3, result);
    assertEquals(3, attempts.get());
    assertEquals(1, count());

    Supplier<Integer> supplier =
        () -> {
          throw new IllegalArgumentException("not retryable");
        };
    assertThrows(IllegalArgumentException.class, () -> DataRetry.execute(policy, supplier));
  }
}
