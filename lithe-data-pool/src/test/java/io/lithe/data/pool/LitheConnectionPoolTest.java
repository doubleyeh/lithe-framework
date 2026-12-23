package io.lithe.data.pool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.dialect.mysql.MySqlDataSources;
import io.lithe.data.jdbc.JdbcDataAccess;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LitheConnectionPoolTest {

  private String url;
  private String user;
  private String password;
  private String table;
  private DataSource delegate;
  private LitheConnectionPool pool;

  @BeforeEach
  void setUp() {
    url = System.getenv("LITHE_TEST_MYSQL_URL");
    user = System.getenv("LITHE_TEST_MYSQL_USER");
    password = System.getenv("LITHE_TEST_MYSQL_PASSWORD");
    Assumptions.assumeTrue(
        url != null && !url.isBlank() && user != null, "LITHE_TEST_MYSQL_* not configured");
    table = "pool_test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    delegate = MySqlDataSources.create(url, user, password == null ? "" : password);
    pool = new LitheConnectionPool(delegate, PoolConfig.of(2));
    try (Connection connection = delegate.getConnection();
        PreparedStatement statement =
            connection.prepareStatement(
                "CREATE TABLE " + table + " (id INT PRIMARY KEY, value INT NOT NULL)")) {
      statement.execute();
    } catch (SQLException ex) {
      throw new IllegalStateException(ex);
    }
  }

  @AfterEach
  void tearDown() {
    if (pool != null) pool.close();
    if (delegate != null && table != null) {
      try (Connection connection = delegate.getConnection();
          PreparedStatement statement =
              connection.prepareStatement("DROP TABLE IF EXISTS " + table)) {
        statement.execute();
      } catch (SQLException ignored) {
        // ignored
      }
    }
  }

  private int count() throws SQLException {
    try (Connection connection = pool.getConnection();
        PreparedStatement statement = connection.prepareStatement("SELECT COUNT(*) FROM " + table);
        ResultSet result = statement.executeQuery()) {
      result.next();
      return result.getInt(1);
    }
  }

  @Test
  void reusesIdleConnectionAndTracksStats() throws Exception {
    Connection first = pool.getConnection();
    assertTrue(first.getAutoCommit());
    PoolStats active = pool.stats();
    assertEquals(1, active.active());
    assertEquals(0, active.idle());
    assertEquals(1, active.total());
    first.close();
    PoolStats idle = pool.stats();
    assertEquals(0, idle.active());
    assertEquals(1, idle.idle());
    assertEquals(1, idle.total());
    Connection second = pool.getConnection();
    assertFalse(second.isClosed());
    second.close();
    assertEquals(1, pool.stats().idle());
    assertEquals(0, pool.stats().waiters());
  }

  @Test
  void closeRollsBackUncommittedWorkAndResetsAutoCommit() throws Exception {
    Connection connection = pool.getConnection();
    connection.setAutoCommit(false);
    try (PreparedStatement statement =
        connection.prepareStatement("INSERT INTO " + table + " (id, value) VALUES (1, 10)")) {
      statement.executeUpdate();
    }
    connection.close();
    assertEquals(0, count());
    Connection reused = pool.getConnection();
    assertTrue(reused.getAutoCommit());
    reused.close();
  }

  @Test
  void borrowTimeoutReportsWaitersAndRecoversAfterRelease() throws Exception {
    LitheConnectionPool shortPool =
        new LitheConnectionPool(
            MySqlDataSources.create(url, user, password == null ? "" : password),
            new PoolConfig(1, Duration.ofMillis(80), Duration.ofSeconds(1)));
    try {
      Connection held = shortPool.getConnection();
      SQLException timeout = assertThrows(SQLException.class, shortPool::getConnection);
      assertTrue(timeout.getMessage().contains("timed out"));
      PoolStats stats = shortPool.stats();
      assertEquals(1, stats.active());
      assertEquals(0, stats.waiters());
      held.close();
      Connection again = shortPool.getConnection();
      assertNotNull(again);
      again.close();
      assertEquals(0, shortPool.stats().active());
    } finally {
      shortPool.close();
    }
  }

  @Test
  void closedPoolRejectsBorrowAndClosesIdleConnections() throws Exception {
    Connection connection = pool.getConnection();
    connection.close();
    pool.close();
    assertTrue(pool.stats().closed());
    assertEquals(0, pool.stats().idle());
    assertThrows(SQLException.class, pool::getConnection);
    pool.close();
  }

  @Test
  void creditBasedBorrowDoesNotReturnToUnlimitedPool() throws Exception {
    try (Connection connection = pool.getConnection(user, password == null ? "" : password)) {
      assertNotNull(connection);
      try (PreparedStatement statement =
          connection.prepareStatement("INSERT INTO " + table + " (id, value) VALUES (7, 70)")) {
        statement.executeUpdate();
      }
    }
    assertEquals(0, pool.stats().active());
    assertEquals(0, pool.stats().idle());
    assertEquals(1, count());
  }

  @Test
  void virtualThreadTransactionsShareBoundedPool() throws Exception {
    LitheConnectionPool bounded =
        new LitheConnectionPool(
            MySqlDataSources.create(url, user, password == null ? "" : password),
            new PoolConfig(4, Duration.ofSeconds(10), Duration.ofSeconds(1)));
    JdbcDataAccess access = JdbcDataAccess.builder(bounded).build();
    try {
      int tasks = 24;
      try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < tasks; i++) {
          int id = i;
          futures.add(
              executor.submit(
                  () ->
                      access
                          .transaction()
                          .required(
                              session -> {
                                Thread.sleep(5);
                                return session
                                    .sql()
                                    .update(
                                        "INSERT INTO " + table + " (id, value) VALUES (?, ?)",
                                        id,
                                        id);
                              })));
        }
        for (Future<Integer> future : futures) assertEquals(1, future.get(15, TimeUnit.SECONDS));
      }
      assertEquals(tasks, count());
      PoolStats stats = bounded.stats();
      assertEquals(0, stats.active());
      assertEquals(0, stats.waiters());
      assertTrue(stats.total() <= 4);
    } finally {
      bounded.close();
      access.close();
    }
  }
}
