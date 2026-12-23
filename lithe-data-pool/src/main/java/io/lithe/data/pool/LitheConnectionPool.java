package io.lithe.data.pool;

import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.sql.DataSource;

public final class LitheConnectionPool implements DataSource, AutoCloseable {

  private static final Logger LOG = Logger.getLogger(LitheConnectionPool.class.getName());

  private final DataSource delegate;
  private final PoolConfig config;
  private final Semaphore permits;
  private final ConcurrentLinkedQueue<IdleEntry> idle = new ConcurrentLinkedQueue<>();
  private final Map<Connection, Lease> leases = new ConcurrentHashMap<>();
  private final AtomicInteger active = new AtomicInteger();
  private final AtomicInteger live = new AtomicInteger();
  private final AtomicInteger waiters = new AtomicInteger();
  private final AtomicBoolean closed = new AtomicBoolean();
  private final AtomicLong leaked = new AtomicLong();
  private final AtomicLong evicted = new AtomicLong();
  private final Thread maintenanceThread;

  public LitheConnectionPool(DataSource delegate) {
    this(delegate, PoolConfig.defaults());
  }

  public LitheConnectionPool(DataSource delegate, PoolConfig config) {
    this.delegate = Objects.requireNonNull(delegate, "delegate");
    this.config = Objects.requireNonNull(config, "config");
    this.permits = new Semaphore(config.maxSize(), true);
    this.maintenanceThread = startMaintenance();
  }

  private Thread startMaintenance() {
    // Background maintenance requires an explicit interval; leak detection alone can still be
    // triggered deterministically via runMaintenance().
    long interval = config.idleEvictionInterval().toMillis();
    if (interval <= 0) return null;
    return Thread.ofVirtual()
        .name("lithe-pool-maintenance")
        .start(
            () -> {
              while (!closed.get()) {
                try {
                  Thread.sleep(Math.min(interval, 1000L));
                  if (!closed.get()) runMaintenance();
                } catch (InterruptedException ex) {
                  Thread.currentThread().interrupt();
                  return;
                } catch (RuntimeException ex) {
                  LOG.log(Level.WARNING, "pool maintenance iteration failed", ex);
                }
              }
            });
  }

  /** Runs one leak-detection and idle-eviction pass immediately. */
  public void runMaintenance() {
    long now = System.nanoTime();
    if (!config.leakDetectionThreshold().isZero()) {
      long thresholdNanos = config.leakDetectionThreshold().toNanos();
      for (Map.Entry<Connection, Lease> entry : leases.entrySet()) {
        Lease lease = entry.getValue();
        if (lease == null || now - lease.borrowedAtNanos() < thresholdNanos) continue;
        if (!leases.remove(entry.getKey(), lease)) continue;
        leaked.incrementAndGet();
        LOG.warning(
            "reclaiming pooled connection held longer than " + config.leakDetectionThreshold());
        lease.handler().markClosed();
        closeQuietly(lease.raw());
        live.decrementAndGet();
        active.decrementAndGet();
        permits.release();
      }
    }
    if (!config.maxIdleTime().isZero()) {
      long maxIdleNanos = config.maxIdleTime().toNanos();
      IdleEntry entry;
      while ((entry = idle.peek()) != null) {
        if (now - entry.idleSinceNanos() < maxIdleNanos) break;
        if (!idle.remove(entry)) continue;
        closeQuietly(entry.connection());
        live.decrementAndGet();
        evicted.incrementAndGet();
      }
    }
  }

  @Override
  public Connection getConnection() throws SQLException {
    if (closed.get()) throw new SQLException("connection pool is closed");
    acquirePermit();
    try {
      Connection raw = pollValidIdle();
      if (raw == null) {
        raw = delegate.getConnection();
        live.incrementAndGet();
      }
      if (raw == null) throw new SQLException("data source returned a null connection");
      active.incrementAndGet();
      return wrap(raw, true);
    } catch (SQLException | RuntimeException ex) {
      permits.release();
      throw ex;
    }
  }

  @Override
  public Connection getConnection(String username, String password) throws SQLException {
    if (closed.get()) throw new SQLException("connection pool is closed");
    Objects.requireNonNull(username, "username");
    acquirePermit();
    try {
      Connection raw = delegate.getConnection(username, password);
      live.incrementAndGet();
      active.incrementAndGet();
      return wrap(raw, false);
    } catch (SQLException | RuntimeException ex) {
      permits.release();
      throw ex;
    }
  }

  private boolean acquirePermit() throws SQLException {
    long timeoutMillis = Math.max(0L, config.borrowTimeout().toMillis());
    waiters.incrementAndGet();
    try {
      boolean acquired = permits.tryAcquire(Math.max(1L, timeoutMillis), TimeUnit.MILLISECONDS);
      if (!acquired) {
        throw new SQLException(
            "timed out waiting for a pooled connection after " + timeoutMillis + " ms");
      }
      return true;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new SQLException("interrupted while waiting for a pooled connection", ex);
    } finally {
      waiters.decrementAndGet();
    }
  }

  private Connection pollValidIdle() throws SQLException {
    IdleEntry candidate;
    while ((candidate = idle.poll()) != null) {
      Connection connection = candidate.connection();
      if (isValid(connection)) return connection;
      closeQuietly(connection);
      live.decrementAndGet();
    }
    return null;
  }

  private boolean isValid(Connection connection) {
    try {
      if (connection.isClosed()) return false;
      int seconds = (int) Math.max(1L, config.validationTimeout().toSeconds());
      return connection.isValid(seconds);
    } catch (SQLException ex) {
      return false;
    }
  }

  private Connection wrap(Connection raw) {
    return wrap(raw, true);
  }

  private Connection wrap(Connection raw, boolean returnToPool) {
    PooledConnectionHandler handler = new PooledConnectionHandler(raw, returnToPool);
    Connection proxy =
        (Connection)
            Proxy.newProxyInstance(
                Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, handler);
    Throwable acquirer =
        config.leakDetectionThreshold().isZero() ? null : new Throwable("acquired here");
    leases.put(proxy, new Lease(raw, System.nanoTime(), handler, acquirer));
    return proxy;
  }

  private void release(Connection proxy, Connection raw, boolean broken) {
    leases.remove(proxy);
    active.decrementAndGet();
    if (closed.get() || broken) {
      closeQuietly(raw);
      live.decrementAndGet();
    } else {
      idle.offer(new IdleEntry(raw, System.nanoTime()));
    }
    permits.release();
  }

  public PoolStats stats() {
    return new PoolStats(
        live.get(),
        idle.size(),
        active.get(),
        waiters.get(),
        closed.get(),
        leaked.get(),
        evicted.get());
  }

  @Override
  public void close() {
    if (!closed.compareAndSet(false, true)) return;
    if (maintenanceThread != null) maintenanceThread.interrupt();
    IdleEntry entry;
    while ((entry = idle.poll()) != null) {
      closeQuietly(entry.connection());
      live.decrementAndGet();
    }
  }

  private void closeQuietly(Connection connection) {
    try {
      connection.close();
    } catch (SQLException ignored) {
      // Closing a discarded pooled connection is best-effort.
    }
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
    if (iface.isInstance(this)) return iface.cast(this);
    throw new SQLException("not a wrapper for " + iface.getName());
  }

  @Override
  public boolean isWrapperFor(Class<?> iface) {
    return iface.isInstance(this);
  }

  private record IdleEntry(Connection connection, long idleSinceNanos) {}

  private record Lease(
      Connection raw, long borrowedAtNanos, PooledConnectionHandler handler, Throwable acquirer) {}

  private final class PooledConnectionHandler implements InvocationHandler {
    private final Connection raw;
    private final boolean returnToPool;
    private final AtomicBoolean closed = new AtomicBoolean();

    private PooledConnectionHandler(Connection raw, boolean returnToPool) {
      this.raw = raw;
      this.returnToPool = returnToPool;
    }

    void markClosed() {
      closed.set(true);
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
      String name = method.getName();
      if ("close".equals(name) && method.getParameterCount() == 0) {
        if (closed.compareAndSet(false, true)) {
          boolean broken = false;
          try {
            if (!raw.getAutoCommit()) {
              raw.rollback();
              raw.setAutoCommit(true);
            }
            if (raw.isReadOnly()) raw.setReadOnly(false);
          } catch (SQLException ex) {
            broken = true;
          }
          Connection connectionProxy = (Connection) proxy;
          if (returnToPool) {
            release(connectionProxy, raw, broken);
          } else {
            leases.remove(connectionProxy);
            active.decrementAndGet();
            closeQuietly(raw);
            live.decrementAndGet();
            permits.release();
          }
        }
        return null;
      }
      if ("isClosed".equals(name) && method.getParameterCount() == 0) {
        return closed.get() || raw.isClosed();
      }
      if ("equals".equals(name) && method.getParameterCount() == 1) {
        return proxy == args[0];
      }
      if ("hashCode".equals(name) && method.getParameterCount() == 0) {
        return System.identityHashCode(proxy);
      }
      if ("toString".equals(name) && method.getParameterCount() == 0) {
        return "PooledConnection[" + raw + "]";
      }
      if ("unwrap".equals(name) && method.getParameterCount() == 1) {
        Class<?> type = (Class<?>) args[0];
        if (type.isInstance(raw)) return type.cast(raw);
      }
      if ("isWrapperFor".equals(name) && method.getParameterCount() == 1) {
        Class<?> type = (Class<?>) args[0];
        return type.isInstance(raw);
      }
      if (closed.get()) throw new SQLException("pooled connection is closed");
      try {
        return method.invoke(raw, args);
      } catch (InvocationTargetException ex) {
        throw ex.getCause();
      }
    }
  }
}
