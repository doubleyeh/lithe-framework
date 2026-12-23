package io.lithe.data.pool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class PoolMaintenanceTest {

  private static final class FakeSource implements DataSource {
    final List<PoolEdgeTest.FakeConn> created = new ArrayList<>();

    @Override
    public Connection getConnection() {
      PoolEdgeTest.FakeConn conn = new PoolEdgeTest.FakeConn();
      created.add(conn);
      return conn.proxy();
    }

    @Override
    public Connection getConnection(String u, String p) {
      return getConnection();
    }

    @Override
    public PrintWriter getLogWriter() {
      return null;
    }

    @Override
    public void setLogWriter(PrintWriter out) {}

    @Override
    public void setLoginTimeout(int seconds) {}

    @Override
    public int getLoginTimeout() {
      return 0;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
      throw new SQLFeatureNotSupportedException();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
      throw new SQLException();
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
      return false;
    }
  }

  @Test
  void leakDetectionReclaimsAbandonedConnection() throws Exception {
    FakeSource source = new FakeSource();
    PoolConfig config =
        PoolConfig.withMaintenance(
            1,
            Duration.ofMillis(10),
            Duration.ofSeconds(1),
            Duration.ofMillis(30),
            Duration.ZERO,
            Duration.ZERO);
    try (LitheConnectionPool pool = new LitheConnectionPool(source, config)) {
      Connection leaked = pool.getConnection();
      assertEquals(1, pool.stats().active());
      Thread.sleep(45);
      pool.runMaintenance();
      PoolStats stats = pool.stats();
      assertEquals(1, stats.leakedConnections());
      assertEquals(0, stats.active(), "abandoned lease must be reclaimed");
      assertEquals(0, stats.total(), "reclaimed physical connection must be closed");
      assertTrue(leaked.isClosed(), "reclaimed proxy must be closed");
      assertThrows(SQLException.class, leaked::getCatalog);
      // Permit was returned so the pool remains usable.
      Connection next = pool.getConnection();
      assertEquals(2, source.created.size());
      next.close();
    }
  }

  @Test
  void idleEvictionRemovesStaleConnections() throws Exception {
    FakeSource source = new FakeSource();
    PoolConfig config =
        PoolConfig.withMaintenance(
            2,
            Duration.ofMillis(10),
            Duration.ofSeconds(1),
            Duration.ZERO,
            Duration.ofMillis(10),
            Duration.ofMillis(30));
    try (LitheConnectionPool pool = new LitheConnectionPool(source, config)) {
      Connection first = pool.getConnection();
      first.close();
      assertEquals(1, pool.stats().idle());
      Thread.sleep(45);
      pool.runMaintenance();
      PoolStats stats = pool.stats();
      assertEquals(1, stats.evictedConnections());
      assertEquals(0, stats.idle());
      assertEquals(0, stats.total());
    }
  }
}
