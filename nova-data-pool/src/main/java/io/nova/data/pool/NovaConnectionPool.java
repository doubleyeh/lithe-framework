package io.nova.data.pool;

import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import javax.sql.DataSource;

public final class NovaConnectionPool implements DataSource, AutoCloseable {

  private final DataSource delegate;
  private final PoolConfig config;
  private final Semaphore permits;
  private final ConcurrentLinkedQueue<Connection> idle = new ConcurrentLinkedQueue<>();
  private final AtomicInteger active = new AtomicInteger();
  private final AtomicInteger live = new AtomicInteger();
  private final AtomicInteger waiters = new AtomicInteger();
  private final AtomicBoolean closed = new AtomicBoolean();

  public NovaConnectionPool(DataSource delegate) {
    this(delegate, PoolConfig.defaults());
  }

  public NovaConnectionPool(DataSource delegate, PoolConfig config) {
    this.delegate = Objects.requireNonNull(delegate, "delegate");
    this.config = Objects.requireNonNull(config, "config");
    this.permits = new Semaphore(config.maxSize(), true);
  }

  @Override
  public Connection getConnection() throws SQLException {
    if (closed.get()) throw new SQLException("connection pool is closed");
    long timeoutMillis = Math.max(0L, config.borrowTimeout().toMillis());
    boolean acquired;
    waiters.incrementAndGet();
    try {
      acquired = permits.tryAcquire(Math.max(1L, timeoutMillis), TimeUnit.MILLISECONDS);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new SQLException("interrupted while waiting for a pooled connection", ex);
    } finally {
      waiters.decrementAndGet();
    }
    if (!acquired) {
      throw new SQLException(
          "timed out waiting for a pooled connection after " + timeoutMillis + " ms");
    }
    try {
      Connection raw = pollValidIdle();
      if (raw == null) {
        raw = delegate.getConnection();
        live.incrementAndGet();
      }
      if (raw == null) throw new SQLException("data source returned a null connection");
      active.incrementAndGet();
      return wrap(raw);
    } catch (SQLException | RuntimeException ex) {
      permits.release();
      throw ex;
    }
  }

  @Override
  public Connection getConnection(String username, String password) throws SQLException {
    if (closed.get()) throw new SQLException("connection pool is closed");
    Objects.requireNonNull(username, "username");
    long timeoutMillis = Math.max(0L, config.borrowTimeout().toMillis());
    boolean acquired;
    waiters.incrementAndGet();
    try {
      acquired = permits.tryAcquire(Math.max(1L, timeoutMillis), TimeUnit.MILLISECONDS);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new SQLException("interrupted while waiting for a pooled connection", ex);
    } finally {
      waiters.decrementAndGet();
    }
    if (!acquired) {
      throw new SQLException(
          "timed out waiting for a pooled connection after " + timeoutMillis + " ms");
    }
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

  private Connection pollValidIdle() throws SQLException {
    Connection candidate;
    while ((candidate = idle.poll()) != null) {
      if (isValid(candidate)) return candidate;
      closeQuietly(candidate);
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
    InvocationHandler handler = new PooledConnectionHandler(raw, returnToPool);
    return (Connection)
        Proxy.newProxyInstance(
            Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, handler);
  }

  private void release(Connection raw, boolean broken) {
    active.decrementAndGet();
    if (closed.get() || broken) {
      closeQuietly(raw);
      live.decrementAndGet();
    } else {
      idle.offer(raw);
    }
    permits.release();
  }

  public PoolStats stats() {
    return new PoolStats(live.get(), idle.size(), active.get(), waiters.get(), closed.get());
  }

  @Override
  public void close() {
    if (!closed.compareAndSet(false, true)) return;
    Connection raw;
    while ((raw = idle.poll()) != null) {
      closeQuietly(raw);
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

  private final class PooledConnectionHandler implements InvocationHandler {
    private final Connection raw;
    private final boolean returnToPool;
    private final AtomicBoolean closed = new AtomicBoolean();

    private PooledConnectionHandler(Connection raw, boolean returnToPool) {
      this.raw = raw;
      this.returnToPool = returnToPool;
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
          if (returnToPool) {
            release(raw, broken);
          } else {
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
