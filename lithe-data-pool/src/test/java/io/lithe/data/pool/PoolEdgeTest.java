package io.lithe.data.pool;

import static org.junit.jupiter.api.Assertions.*;

import java.io.PrintWriter;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class PoolEdgeTest {

  static final class FakeConn {
    boolean autoCommit = true;
    boolean readOnly;
    boolean closed;
    boolean valid = true;
    boolean throwOnValidation;
    boolean failRollback;
    final AtomicInteger closes = new AtomicInteger();
    final List<String> calls = new ArrayList<>();

    Connection proxy() {
      return (Connection)
          Proxy.newProxyInstance(
              PoolEdgeTest.class.getClassLoader(),
              new Class<?>[] {Connection.class},
              (p, m, a) ->
                  switch (m.getName()) {
                    case "close" -> {
                      closed = true;
                      closes.incrementAndGet();
                      calls.add("close");
                      yield null;
                    }
                    case "isClosed" -> closed;
                    case "isValid" -> {
                      if (throwOnValidation) throw new SQLException("valid fail");
                      yield valid;
                    }
                    case "getAutoCommit" -> autoCommit;
                    case "setAutoCommit" -> {
                      calls.add("setAutoCommit:" + a[0]);
                      autoCommit = (Boolean) a[0];
                      yield null;
                    }
                    case "isReadOnly" -> readOnly;
                    case "setReadOnly" -> {
                      calls.add("setReadOnly:" + a[0]);
                      readOnly = (Boolean) a[0];
                      yield null;
                    }
                    case "rollback" -> {
                      calls.add("rollback");
                      if (failRollback) throw new SQLException("rollback fail");
                      yield null;
                    }
                    case "getCatalog" -> "cat";
                    case "equals" -> p == a[0];
                    case "hashCode" -> System.identityHashCode(p);
                    case "toString" -> "fake-conn";
                    default -> {
                      if (m.getReturnType() == boolean.class) yield false;
                      if (m.getReturnType() == int.class) yield 0;
                      yield null;
                    }
                  });
    }
  }

  static final class FakeDataSource implements DataSource {
    final AtomicReference<FakeConn> next = new AtomicReference<>();
    final List<FakeConn> created = new ArrayList<>();
    boolean returnNull;
    boolean throwOnGet;
    boolean failUserGet;
    boolean valid = true;
    PrintWriter writer;
    int loginTimeout;
    Logger parentLogger;

    @Override
    public Connection getConnection() throws SQLException {
      if (throwOnGet) throw new SQLException("get fail");
      if (returnNull) return null;
      FakeConn conn = new FakeConn();
      conn.valid = valid;
      created.add(conn);
      return conn.proxy();
    }

    @Override
    public Connection getConnection(String user, String pass) throws SQLException {
      if (failUserGet) throw new SQLException("user get fail");
      if (returnNull) return null;
      FakeConn conn = new FakeConn();
      created.add(conn);
      return conn.proxy();
    }

    @Override
    public PrintWriter getLogWriter() {
      return writer;
    }

    @Override
    public void setLogWriter(PrintWriter out) {
      writer = out;
    }

    @Override
    public void setLoginTimeout(int seconds) {
      loginTimeout = seconds;
    }

    @Override
    public int getLoginTimeout() {
      return loginTimeout;
    }

    @Override
    public Logger getParentLogger() {
      return parentLogger;
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
      throw new SQLException("no unwrap");
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
      return false;
    }
  }

  @Test
  void delegatesDataSourceMethodsAndUnwrap() throws Exception {
    assertThrows(NullPointerException.class, () -> new LitheConnectionPool(null));
    assertThrows(
        NullPointerException.class, () -> new LitheConnectionPool(new FakeDataSource(), null));
    FakeDataSource ds = new FakeDataSource();
    LitheConnectionPool pool = new LitheConnectionPool(ds);
    PrintWriter pw = new PrintWriter(System.out);
    pool.setLogWriter(pw);
    assertSame(pw, pool.getLogWriter());
    pool.setLoginTimeout(9);
    assertEquals(9, pool.getLoginTimeout());
    assertNull(pool.getParentLogger());
    assertTrue(pool.isWrapperFor(LitheConnectionPool.class));
    assertFalse(pool.isWrapperFor(String.class));
    assertSame(pool, pool.unwrap(LitheConnectionPool.class));
    assertThrows(SQLException.class, () -> pool.unwrap(String.class));
    assertEquals(new PoolStats(0, 0, 0, 0, false), pool.stats());
  }

  @Test
  void borrowFailuresTimeoutsAndCredentialConnections() throws Exception {
    FakeDataSource ds = new FakeDataSource();
    ds.throwOnGet = true;
    LitheConnectionPool pool = new LitheConnectionPool(ds, PoolConfig.of(1));
    assertThrows(SQLException.class, pool::getConnection);
    assertEquals(0, pool.stats().active());

    ds.throwOnGet = false;
    ds.returnNull = true;
    assertThrows(SQLException.class, pool::getConnection);
    ds.returnNull = false;

    Connection first = pool.getConnection();
    assertThrows(SQLException.class, pool::getConnection);
    assertTrue(pool.stats().waiters() >= 0);
    first.close();
    first.close();
    assertEquals(1, pool.stats().idle());

    ds.failUserGet = true;
    assertThrows(SQLException.class, () -> pool.getConnection("u", "p"));
    assertThrows(NullPointerException.class, () -> pool.getConnection(null, "p"));
    ds.failUserGet = false;
    Connection userConn = pool.getConnection("u", "p");
    assertNotNull(userConn);
    userConn.close();
    assertThrows(SQLException.class, () -> userConn.prepareStatement("select 1"));

    pool.close();
    pool.close();
    assertTrue(pool.stats().closed());
    assertThrows(SQLException.class, pool::getConnection);
    assertThrows(SQLException.class, () -> pool.getConnection("u", "p"));
  }

  @Test
  void pooledConnectionWrapperResetsStateAndHandlesBrokenOrInvalidConnections() throws Exception {
    FakeDataSource ds = new FakeDataSource();
    LitheConnectionPool pool = new LitheConnectionPool(ds, PoolConfig.of(2));
    Connection conn = pool.getConnection();
    FakeConn raw = ds.created.get(0);
    raw.autoCommit = false;
    raw.readOnly = true;
    assertTrue(conn.equals(conn));
    assertFalse(conn.equals("x"));
    assertEquals(System.identityHashCode(conn), conn.hashCode());
    assertTrue(conn.toString().startsWith("PooledConnection["));
    assertTrue(conn.isWrapperFor(FakeConn.class) == false);
    assertEquals("cat", conn.getCatalog());
    conn.close();
    assertTrue(raw.calls.contains("rollback"));
    assertTrue(raw.calls.contains("setAutoCommit:true"));
    assertTrue(raw.calls.contains("setReadOnly:false"));
    assertTrue(conn.isClosed());

    // broken rollback discards connection
    Connection second = pool.getConnection();
    FakeConn raw2 = ds.created.get(0);
    raw2.autoCommit = false;
    raw2.failRollback = true;
    second.close();
    assertTrue(raw2.closed);

    // invalid idle connection is discarded on next borrow
    FakeDataSource ds2 = new FakeDataSource();
    LitheConnectionPool pool2 = new LitheConnectionPool(ds2, PoolConfig.of(2));
    Connection c = pool2.getConnection();
    FakeConn raw3 = ds2.created.get(0);
    c.close();
    raw3.valid = false;
    Connection c2 = pool2.getConnection();
    assertNotNull(c2);
    assertTrue(raw3.closed);
    assertTrue(ds2.created.size() >= 2);
    c2.close();

    // validation throws -> discard
    FakeDataSource ds3 = new FakeDataSource();
    LitheConnectionPool pool3 = new LitheConnectionPool(ds3, PoolConfig.of(2));
    Connection c3 = pool3.getConnection();
    FakeConn raw4 = ds3.created.get(0);
    c3.close();
    raw4.throwOnValidation = true;
    assertNotNull(pool3.getConnection());
  }

  @Test
  void interruptedWaitThrowsSqlException() throws Exception {
    FakeDataSource ds = new FakeDataSource();
    LitheConnectionPool pool =
        new LitheConnectionPool(
            ds, new PoolConfig(1, Duration.ofSeconds(1), Duration.ofSeconds(1)));
    Connection held = pool.getConnection();
    AtomicReference<Throwable> failure = new AtomicReference<>();
    Thread waiter =
        new Thread(
            () -> {
              try {
                pool.getConnection();
              } catch (Throwable ex) {
                failure.set(ex);
              }
            });
    waiter.start();
    Thread.sleep(50);
    waiter.interrupt();
    waiter.join(2000);
    assertInstanceOf(SQLException.class, failure.get());
    held.close();
  }
}
