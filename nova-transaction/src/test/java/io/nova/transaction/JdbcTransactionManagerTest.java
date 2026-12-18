package io.nova.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.nova.jdbc.JdbcConfig;
import io.nova.jdbc.JdbcTemplate;
import io.nova.jdbc.NovaDataException;
import io.nova.jdbc.PooledConnectionProvider;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class JdbcTransactionManagerTest {

  private PooledConnectionProvider provider() {
    return new PooledConnectionProvider(
        JdbcConfig.builder()
            .url("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1")
            .username("sa")
            .maxPoolSize(4)
            .build());
  }

  @Test
  void commitRollbackNestedAndRollbackOnlySemantics() {
    try (PooledConnectionProvider provider = provider()) {
      JdbcTemplate jdbc = new JdbcTemplate(provider);
      JdbcTransactionManager tx = new JdbcTransactionManager(provider);
      jdbc.execute("create table items(id int primary key, name varchar(20))");

      tx.execute(
          () -> {
            jdbc.update("insert into items(id, name) values (?, ?)", 1, "one");
            return null;
          });
      assertEquals(1L, jdbc.queryForLong("select count(*) from items"));

      assertThrows(
          IllegalStateException.class,
          () ->
              tx.execute(
                  () -> {
                    jdbc.update("insert into items(id, name) values (?, ?)", 2, "two");
                    throw new IllegalStateException("boom");
                  }));
      assertEquals(1L, jdbc.queryForLong("select count(*) from items"));

      NovaDataException checked =
          assertThrows(
              NovaDataException.class,
              () ->
                  tx.execute(
                      () -> {
                        jdbc.update("insert into items(id, name) values (?, ?)", 3, "three");
                        throw new IOException("io");
                      }));
      assertEquals(NovaDataException.Reason.TRANSACTION_FAILED, checked.reason());
      assertTrue(checked.getCause() instanceof IOException);
      assertEquals(1L, jdbc.queryForLong("select count(*) from items"));

      tx.execute(
          () -> {
            jdbc.update("insert into items(id, name) values (?, ?)", 4, "outer");
            TransactionStatus nested = tx.begin();
            assertFalse(nested.isNewTransaction());
            jdbc.update("insert into items(id, name) values (?, ?)", 5, "inner");
            tx.commit(nested);
            assertEquals(1L, jdbc.queryForLong("select count(*) from items where id = 5"));
            return null;
          });
      assertEquals(3L, jdbc.queryForLong("select count(*) from items"));

      assertThrows(
          NovaDataException.class,
          () ->
              tx.execute(
                  () -> {
                    jdbc.update("insert into items(id, name) values (?, ?)", 6, "outer");
                    TransactionStatus nested = tx.begin();
                    jdbc.update("insert into items(id, name) values (?, ?)", 7, "inner");
                    tx.rollback(nested);
                    assertTrue(nested.isCompleted());
                    return null;
                  }));
      assertEquals(3L, jdbc.queryForLong("select count(*) from items"));

      TransactionStatus manual = tx.begin();
      assertTrue(manual.isNewTransaction());
      jdbc.update("insert into items(id, name) values (?, ?)", 8, "manual");
      tx.rollback(manual);
      assertTrue(manual.isCompleted());
      assertEquals(3L, jdbc.queryForLong("select count(*) from items"));
      assertTrue(provider.idleCount() == provider.createdCount());
    }
  }

  @Test
  void isolatesConcurrentTransactionsOnSeparateThreads() throws Exception {
    try (PooledConnectionProvider provider = provider()) {
      JdbcTemplate jdbc = new JdbcTemplate(provider);
      JdbcTransactionManager tx = new JdbcTransactionManager(provider);
      jdbc.execute("create table tasks(id int primary key)");
      ExecutorService executor = Executors.newFixedThreadPool(2);
      try {
        CountDownLatch start = new CountDownLatch(1);
        Future<?> first =
            executor.submit(
                () -> {
                  await(start);
                  tx.execute(
                      () -> {
                        jdbc.update("insert into tasks(id) values (?)", 1);
                        sleep();
                        return null;
                      });
                  return null;
                });
        Future<?> second =
            executor.submit(
                () -> {
                  await(start);
                  tx.execute(
                      () -> {
                        jdbc.update("insert into tasks(id) values (?)", 2);
                        sleep();
                        return null;
                      });
                  return null;
                });
        start.countDown();
        first.get(5, TimeUnit.SECONDS);
        second.get(5, TimeUnit.SECONDS);
      } finally {
        executor.shutdownNow();
      }
      assertEquals(2L, jdbc.queryForLong("select count(*) from tasks"));
      assertEquals(0, provider.activeCount());
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await();
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }

  private static void sleep() {
    try {
      Thread.sleep(30);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }
}
