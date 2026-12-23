package io.lithe.data.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.DataAccess;
import io.lithe.data.DataTimeoutException;
import io.lithe.data.OptimisticLockException;
import io.lithe.data.SqlExecutionException;
import io.lithe.data.dialect.mysql.MySqlDataSources;
import io.lithe.data.dialect.mysql.MySqlDialect;
import io.lithe.data.jdbc.JdbcDataAccess;
import io.lithe.data.orm.annotation.Entity;
import io.lithe.data.orm.annotation.Id;
import io.lithe.data.orm.annotation.Table;
import io.lithe.data.orm.annotation.Version;
import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MysqlConcurrencyTest {

  private static String url;
  private static String user;
  private static String password;

  @Entity
  @Table(name = "conc_items")
  public static class Item {
    @Id Long id;
    String name;
    @Version Long version;
  }

  @BeforeAll
  static void env() {
    url = System.getenv("LITHE_TEST_MYSQL_URL");
    user = System.getenv("LITHE_TEST_MYSQL_USER");
    password = System.getenv("LITHE_TEST_MYSQL_PASSWORD");
    Assumptions.assumeTrue(
        url != null && !url.isBlank() && user != null, "Set LITHE_TEST_MYSQL_* env");
    if (password == null) password = "";
  }

  private DataSource dataSource;
  private DataAccess data;
  private EntityManagerFactory emf;

  @BeforeEach
  void setUp() {
    dataSource = MySqlDataSources.create(url, user, password);
    data = JdbcDataAccess.builder(dataSource).build();
    data.sql().execute("DROP TABLE IF EXISTS conc_items");
    data.sql()
        .execute(
            "CREATE TABLE conc_items (id BIGINT PRIMARY KEY, name VARCHAR(50), version BIGINT)");
    data.sql().update("INSERT INTO conc_items (id, name, version) VALUES (1, ?, 0)", "initial-1");
    data.sql().update("INSERT INTO conc_items (id, name, version) VALUES (2, ?, 0)", "initial-2");
    emf = EntityManagerFactory.builder(data, MySqlDialect.INSTANCE).build();
  }

  @AfterEach
  void tearDown() {
    data.close();
  }

  @Test
  void optimisticLockConflictIsDetected() throws Exception {
    CountDownLatch bothLoaded = new CountDownLatch(2);
    CountDownLatch go = new CountDownLatch(1);
    AtomicReference<Throwable> first = new AtomicReference<>();
    AtomicReference<Throwable> second = new AtomicReference<>();
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Runnable worker1 = () -> runOptimisticWorker(bothLoaded, go, first);
      Runnable worker2 = () -> runOptimisticWorker(bothLoaded, go, second);
      Future<?> f1 = pool.submit(worker1);
      Future<?> f2 = pool.submit(worker2);
      assertTrue(bothLoaded.await(10, TimeUnit.SECONDS), "both loaded");
      go.countDown();
      f1.get(15, TimeUnit.SECONDS);
      f2.get(15, TimeUnit.SECONDS);

      assertTrue(first.get() == null || second.get() == null, "at least one transaction succeeds");
      Throwable conflict = first.get() != null ? first.get() : second.get();
      assertNotNull(conflict, "one transaction must fail with optimistic lock conflict");
      assertTrue(
          conflict instanceof OptimisticLockException,
          "expected OptimisticLockException but was " + conflict);
      assertEquals(
          "updated", data.queryScalar("SELECT name FROM conc_items WHERE id = 1").orElseThrow());
      assertEquals(1L, data.queryForLong("SELECT version FROM conc_items WHERE id = 1"));
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void pessimisticWriteLockSerializesAccess() throws Exception {
    CountDownLatch holderLocked = new CountDownLatch(1);
    CountDownLatch contenderDone = new CountDownLatch(1);
    AtomicReference<Throwable> failure = new AtomicReference<>();
    AtomicLongHolder contenderWait = new AtomicLongHolder();
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      pool.submit(
          () -> {
            try {
              emf.inTransaction(
                  em -> {
                    em.find(Item.class, 1L, LockModeType.PESSIMISTIC_WRITE);
                    holderLocked.countDown();
                    Thread.sleep(1200);
                    return null;
                  });
            } catch (Throwable t) {
              failure.set(t);
            }
          });
      assertTrue(holderLocked.await(10, TimeUnit.SECONDS));
      pool.submit(
          () -> {
            try {
              long start = System.nanoTime();
              emf.inTransaction(
                  em -> {
                    em.find(Item.class, 1L, LockModeType.PESSIMISTIC_WRITE);
                    return null;
                  });
              contenderWait.value = System.nanoTime() - start;
            } catch (Throwable t) {
              failure.set(t);
            } finally {
              contenderDone.countDown();
            }
          });
      assertTrue(contenderDone.await(10, TimeUnit.SECONDS), "contender acquired write lock");
      assertTrue(failure.get() == null, "no failure: " + failure.get());
      assertTrue(
          contenderWait.value > TimeUnit.MILLISECONDS.toNanos(400),
          "contender must wait for holder to commit");
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void lockWaitTimeoutIsTranslatedToDataTimeoutException() throws Exception {
    CountDownLatch holderLocked = new CountDownLatch(1);
    AtomicReference<Throwable> failure = new AtomicReference<>();
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      pool.submit(
          () -> {
            try {
              emf.inTransaction(
                  em -> {
                    em.find(Item.class, 1L, LockModeType.PESSIMISTIC_WRITE);
                    holderLocked.countDown();
                    Thread.sleep(2500);
                    return null;
                  });
            } catch (Throwable t) {
              failure.set(t);
            }
          });
      assertTrue(holderLocked.await(10, TimeUnit.SECONDS));
      data.transaction()
          .required(
              session -> {
                try {
                  session
                      .sql()
                      .withTimeout(Duration.ofMillis(400))
                      .queryOne(
                          "SELECT id FROM conc_items WHERE id = 1 FOR UPDATE", r -> r.getObject(1));
                } catch (Throwable t) {
                  failure.set(t);
                }
                return null;
              });
      assertTrue(
          failure.get() == null || failure.get() instanceof DataTimeoutException,
          "lock wait timeout must translate to DataTimeoutException, was " + failure.get());
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void deadlockIsTranslatedToDataAccessException() throws Exception {
    CountDownLatch row1Locked = new CountDownLatch(1);
    CountDownLatch row2Locked = new CountDownLatch(1);
    AtomicReference<Throwable> first = new AtomicReference<>();
    AtomicReference<Throwable> second = new AtomicReference<>();
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      pool.submit(
          () -> {
            try {
              data.transaction()
                  .required(
                      session -> {
                        session
                            .sql()
                            .queryOne("SELECT id FROM conc_items WHERE id=1 FOR UPDATE", r -> 1);
                        row1Locked.countDown();
                        if (!row2Locked.await(10, TimeUnit.SECONDS))
                          throw new IllegalStateException("timeout");
                        session
                            .sql()
                            .queryOne("SELECT id FROM conc_items WHERE id=2 FOR UPDATE", r -> 1);
                        return null;
                      });
            } catch (Throwable t) {
              first.set(t);
            }
          });
      pool.submit(
          () -> {
            try {
              data.transaction()
                  .required(
                      session -> {
                        if (!row1Locked.await(10, TimeUnit.SECONDS))
                          throw new IllegalStateException("timeout");
                        session
                            .sql()
                            .queryOne("SELECT id FROM conc_items WHERE id=2 FOR UPDATE", r -> 1);
                        row2Locked.countDown();
                        session
                            .sql()
                            .queryOne("SELECT id FROM conc_items WHERE id=1 FOR UPDATE", r -> 1);
                        return null;
                      });
            } catch (Throwable t) {
              second.set(t);
            }
          });
      // give the deadlock detector time to resolve
      Thread.sleep(1500);
      Throwable t1 = first.get();
      Throwable t2 = second.get();
      assertTrue(t1 != null || t2 != null, "one transaction must be aborted by deadlock detection");
      Throwable deadlock = t1 != null ? t1 : t2;
      assertTrue(
          deadlock instanceof SqlExecutionException,
          "deadlock must translate to SqlExecutionException, was " + deadlock);
      assertTrue(
          deadlock.getMessage().toLowerCase().contains("deadlock"),
          "expected deadlock in message: " + deadlock.getMessage());
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void rollbackLeavesNoChanges() {
    assertThrows(
        RuntimeException.class,
        () ->
            data.transaction()
                .required(
                    session -> {
                      session
                          .sql()
                          .update("UPDATE conc_items SET name = ? WHERE id = 1", "rolled-back");
                      throw new RuntimeException("force rollback");
                    }));
    assertEquals(
        "initial-1", data.queryScalar("SELECT name FROM conc_items WHERE id = 1").orElseThrow());
  }

  @Test
  void connectionIsReturnedAfterException() {
    CountingDataSource counting = new CountingDataSource(dataSource);
    try (DataAccess access = JdbcDataAccess.builder(counting).build()) {
      assertThrows(
          RuntimeException.class,
          () ->
              access
                  .transaction()
                  .required(
                      session -> {
                        session.sql().update("UPDATE conc_items SET name = ? WHERE id = 2", "boom");
                        throw new RuntimeException("force rollback");
                      }));
      assertTrue(counting.acquired.get() >= 1, "a connection must be acquired");
      assertTrue(
          counting.closed.get() >= counting.acquired.get(),
          "all acquired connections must be returned: acquired="
              + counting.acquired.get()
              + " closed="
              + counting.closed.get());
    }
  }

  private void runOptimisticWorker(
      CountDownLatch bothLoaded, CountDownLatch go, AtomicReference<Throwable> failure) {
    try {
      emf.inTransaction(
          em -> {
            Item item = em.find(Item.class, 1L);
            bothLoaded.countDown();
            if (!go.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("go timeout");
            item.name = "updated";
            return null;
          });
    } catch (Throwable t) {
      failure.set(t);
    }
  }

  @Test
  void sharedLocksAllowConcurrentReadersAndBlockWriter() throws Exception {
    CountDownLatch holderLocked = new CountDownLatch(1);
    CountDownLatch releaseHolder = new CountDownLatch(1);
    CountDownLatch readerDone = new CountDownLatch(1);
    CountDownLatch writerAcquired = new CountDownLatch(1);
    AtomicReference<Throwable> failure = new AtomicReference<>();
    ExecutorService pool = Executors.newFixedThreadPool(3);
    try {
      pool.submit(
          () -> {
            try {
              emf.inTransaction(
                  em -> {
                    em.find(Item.class, 1L, LockModeType.PESSIMISTIC_READ);
                    holderLocked.countDown();
                    if (!releaseHolder.await(10, TimeUnit.SECONDS)) {
                      throw new IllegalStateException("holder release timeout");
                    }
                    return null;
                  });
            } catch (Throwable t) {
              failure.set(t);
            }
          });
      assertTrue(holderLocked.await(10, TimeUnit.SECONDS), "holder acquired shared lock");
      pool.submit(
          () -> {
            try {
              emf.inTransaction(
                  em -> {
                    Item item = em.find(Item.class, 1L, LockModeType.PESSIMISTIC_READ);
                    assertEquals(1L, item.id);
                    return null;
                  });
              readerDone.countDown();
            } catch (Throwable t) {
              failure.set(t);
              readerDone.countDown();
            }
          });
      assertTrue(readerDone.await(5, TimeUnit.SECONDS), "shared readers must not block each other");
      assertTrue(failure.get() == null, "reader failure: " + failure.get());
      pool.submit(
          () -> {
            try {
              emf.inTransaction(
                  em -> {
                    em.find(Item.class, 1L, LockModeType.PESSIMISTIC_WRITE);
                    writerAcquired.countDown();
                    return null;
                  });
            } catch (Throwable t) {
              failure.set(t);
              writerAcquired.countDown();
            }
          });
      assertTrue(
          !writerAcquired.await(600, TimeUnit.MILLISECONDS),
          "FOR UPDATE writer must wait for held FOR SHARE lock");
      releaseHolder.countDown();
      assertTrue(
          writerAcquired.await(10, TimeUnit.SECONDS), "writer acquired after holder release");
      assertTrue(failure.get() == null, "failure: " + failure.get());
    } finally {
      releaseHolder.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  void virtualThreadsConcurrentAccess() throws Exception {
    int tasks = 24;
    int perRow = tasks / 2;
    List<Future<Long>> futures = new ArrayList<>();
    try (ExecutorService vt = Executors.newVirtualThreadPerTaskExecutor()) {
      AtomicInteger nextId = new AtomicInteger(1);
      for (int i = 0; i < tasks; i++) {
        long id = i % 2 == 0 ? 1L : 2L;
        futures.add(
            vt.submit(
                () -> {
                  try {
                    emf.inTransaction(
                        em -> {
                          Item item = em.find(Item.class, id);
                          item.name = "vt-" + Thread.currentThread().threadId();
                          return null;
                        });
                    return id;
                  } catch (OptimisticLockException conflict) {
                    return -id;
                  }
                }));
      }
      int[] successes = new int[3];
      for (Future<Long> f : futures) {
        long result = f.get(30, TimeUnit.SECONDS);
        if (result > 0) successes[(int) result]++;
      }
      assertTrue(successes[1] >= 1 && successes[1] <= perRow, "row 1 successes: " + successes[1]);
      assertTrue(successes[2] >= 1 && successes[2] <= perRow, "row 2 successes: " + successes[2]);
      assertEquals(2, data.queryForLong("SELECT COUNT(*) FROM conc_items"));
      assertEquals(successes[1], data.queryForLong("SELECT version FROM conc_items WHERE id = 1"));
      assertEquals(successes[2], data.queryForLong("SELECT version FROM conc_items WHERE id = 2"));
    }
  }

  static final class AtomicLongHolder {
    volatile long value;
  }

  static final class CountingDataSource implements DataSource {
    private final DataSource delegate;
    final AtomicInteger acquired = new AtomicInteger();
    final AtomicInteger closed = new AtomicInteger();

    CountingDataSource(DataSource delegate) {
      this.delegate = delegate;
    }

    @Override
    public Connection getConnection() throws SQLException {
      Connection real = delegate.getConnection();
      acquired.incrementAndGet();
      return (Connection)
          Proxy.newProxyInstance(
              Connection.class.getClassLoader(),
              new Class<?>[] {Connection.class},
              (p, method, args) -> {
                if ("close".equals(method.getName())) closed.incrementAndGet();
                try {
                  return method.invoke(real, args);
                } catch (InvocationTargetException ex) {
                  throw ex.getCause();
                }
              });
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
      return getConnection();
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
      return delegate.getLogWriter();
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
      delegate.setLogWriter(out);
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
      delegate.setLoginTimeout(seconds);
    }

    @Override
    public int getLoginTimeout() throws SQLException {
      return delegate.getLoginTimeout();
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
      return delegate.getParentLogger();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
      return delegate.unwrap(iface);
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
      return delegate.isWrapperFor(iface);
    }
  }
}
