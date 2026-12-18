package io.nova.jdbc;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Bounded thread-safe JDBC connection pool with timeout, validation and reset on release. */
public final class PooledConnectionProvider implements ConnectionProvider {

  private final String url;
  private final String username;
  private final String password;
  private final String driverClassName;
  private final int maxPoolSize;
  private final long timeoutNanos;
  private final Object lock = new Object();
  private final Deque<Connection> idle = new ArrayDeque<>();
  private final Set<Connection> all = ConcurrentHashMap.newKeySet();
  private int created;
  private boolean closed;

  public PooledConnectionProvider(JdbcConfig config) {
    Objects.requireNonNull(config, "config");
    this.url = config.url();
    this.username = config.username();
    this.password = config.password();
    this.driverClassName = config.driverClassName();
    this.maxPoolSize = config.maxPoolSize();
    this.timeoutNanos = config.connectionTimeout().toNanos();
    if (driverClassName != null && !driverClassName.isBlank()) {
      try {
        Class.forName(driverClassName);
      } catch (ClassNotFoundException ex) {
        throw new NovaDataException(
            NovaDataException.Reason.INVALID_CONFIGURATION,
            "JDBC driver not found: " + driverClassName,
            ex);
      }
    }
  }

  @Override
  public Connection getConnection() throws SQLException {
    long deadline = System.nanoTime() + timeoutNanos;
    synchronized (lock) {
      while (true) {
        if (closed) {
          throw new NovaDataException(
              NovaDataException.Reason.POOL_CLOSED, "connection pool is closed");
        }
        while (!idle.isEmpty()) {
          Connection candidate = idle.pollFirst();
          if (isUsable(candidate)) {
            return wrap(candidate);
          }
          discard(candidate);
        }
        if (created < maxPoolSize) {
          created++;
          try {
            Connection connection = openPhysical();
            all.add(connection);
            return wrap(connection);
          } catch (SQLException | RuntimeException ex) {
            created--;
            notifyAll();
            throw ex;
          }
        }
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) {
          throw new NovaDataException(
              NovaDataException.Reason.POOL_EXHAUSTED,
              "timed out waiting for a connection from pool of size " + maxPoolSize);
        }
        try {
          long millis = remaining / 1_000_000L;
          int nanos = (int) (remaining % 1_000_000L);
          lock.wait(millis, nanos);
        } catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
          throw new NovaDataException(
              NovaDataException.Reason.CONNECTION_FAILED,
              "interrupted while waiting for connection",
              ex);
        }
      }
    }
  }

  private Connection openPhysical() throws SQLException {
    if (username.isEmpty() && password.isEmpty()) {
      return DriverManager.getConnection(url);
    }
    return DriverManager.getConnection(url, username, password);
  }

  private static boolean isUsable(Connection connection) {
    try {
      return connection != null && !connection.isClosed();
    } catch (SQLException ex) {
      return false;
    }
  }

  private void discard(Connection connection) {
    if (connection != null) {
      all.remove(connection);
      if (created > 0) {
        created--;
      }
      try {
        connection.close();
      } catch (SQLException ignored) {
      }
    }
  }

  private void release(Connection physical) {
    synchronized (lock) {
      if (closed || !isUsable(physical)) {
        discard(physical);
        lock.notifyAll();
        return;
      }
      try {
        if (!physical.getAutoCommit()) {
          physical.rollback();
          physical.setAutoCommit(true);
        }
        physical.clearWarnings();
        idle.addLast(physical);
      } catch (SQLException ex) {
        discard(physical);
      }
      lock.notifyAll();
    }
  }

  private Connection wrap(Connection physical) {
    AtomicBoolean returned = new AtomicBoolean();
    AtomicReference<Connection> reference = new AtomicReference<>(physical);
    return (Connection)
        Proxy.newProxyInstance(
            Connection.class.getClassLoader(),
            new Class<?>[] {Connection.class},
            (proxy, method, args) -> {
              String name = method.getName();
              if (name.equals("close")) {
                if (returned.compareAndSet(false, true)) {
                  release(physical);
                }
                return null;
              }
              if (name.equals("isClosed")) {
                return returned.get() || physical.isClosed();
              }
              if (name.equals("equals")) {
                return proxy == args[0];
              }
              if (name.equals("hashCode")) {
                return System.identityHashCode(proxy);
              }
              if (name.equals("toString")) {
                return "NovaPooledConnection[" + physical + "]";
              }
              if (returned.get()) {
                throw new SQLException("connection handle is closed");
              }
              try {
                return method.invoke(physical, args);
              } catch (InvocationTargetException ex) {
                Throwable target = ex.getTargetException();
                if (target instanceof SQLException sqlException) {
                  throw sqlException;
                }
                if (target instanceof RuntimeException runtimeException) {
                  throw runtimeException;
                }
                throw new SQLException(target);
              }
            });
  }

  public int activeCount() {
    synchronized (lock) {
      return created - idle.size();
    }
  }

  public int idleCount() {
    synchronized (lock) {
      return idle.size();
    }
  }

  public int createdCount() {
    synchronized (lock) {
      return created;
    }
  }

  @Override
  public void close() {
    synchronized (lock) {
      if (closed) {
        return;
      }
      closed = true;
      for (Connection connection : all) {
        try {
          connection.close();
        } catch (SQLException ignored) {
        }
      }
      all.clear();
      idle.clear();
      created = 0;
      lock.notifyAll();
    }
  }
}
