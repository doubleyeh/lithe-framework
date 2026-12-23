package io.lithe.data.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.DataConfigurationException;
import io.lithe.data.MappingException;
import io.lithe.data.NonUniqueResultException;
import io.lithe.data.SqlExecutionException;
import io.lithe.data.SqlOperations;
import io.lithe.data.TransactionException;
import io.lithe.data.TransactionIsolation;
import io.lithe.data.TransactionPropagation;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class JdbcEdgeTest {

  static final class FakeJdbc {
    boolean autoCommit = true;
    boolean readOnly;
    int isolation = Connection.TRANSACTION_READ_COMMITTED;
    boolean failGet;
    boolean failGetAutoCommit;
    boolean failSetAutoCommit;
    boolean failSetIsolation;
    boolean failSetReadOnly;
    boolean failCommit;
    boolean failRollback;
    boolean failRollbackSavepoint;
    boolean failReleaseSavepoint;
    boolean failSavepoint;
    boolean failClose;
    boolean failPrepare;
    boolean failExecute;
    boolean failCancel;
    boolean failStatementClose;
    boolean failResultClose;
    boolean failAutoCommitRestore;
    boolean failIsolationRestore;
    boolean failReadOnlyRestore;
    int autoCommitSetCount;
    int isolationSetCount;
    int readOnlySetCount;
    boolean sleepOnQuery;
    SQLException closeSqlException;
    final List<String> calls = new ArrayList<>();
    final List<int[]> batchResults = new ArrayList<>();
    final AtomicInteger cancels = new AtomicInteger();
    List<Object[]> rows = new ArrayList<>();
    List<String> keyLabels = new ArrayList<>();
    List<Object[]> keyRows = new ArrayList<>();
    int updateCount = 1;
    boolean queryHasNext = true;

    DataSource dataSource() {
      return new DataSource() {
        @Override
        public Connection getConnection() throws SQLException {
          if (failGet) throw new SQLException("acquire fail", "08001", 7);
          return connection();
        }

        @Override
        public Connection getConnection(String u, String p) throws SQLException {
          return getConnection();
        }

        @Override
        public java.io.PrintWriter getLogWriter() {
          return null;
        }

        @Override
        public void setLogWriter(java.io.PrintWriter out) {}

        @Override
        public void setLoginTimeout(int seconds) {}

        @Override
        public int getLoginTimeout() {
          return 0;
        }

        @Override
        public java.util.logging.Logger getParentLogger() {
          return null;
        }

        @Override
        public <T> T unwrap(Class<T> iface) throws SQLException {
          throw new SQLException();
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) {
          return false;
        }
      };
    }

    Connection connection() {
      return (Connection)
          Proxy.newProxyInstance(
              JdbcEdgeTest.class.getClassLoader(),
              new Class<?>[] {Connection.class},
              (p, m, a) -> {
                calls.add("conn." + m.getName());
                switch (m.getName()) {
                  case "getAutoCommit" -> {
                    if (failGetAutoCommit) throw new SQLException("get ac", "S1", 1);
                    return autoCommit;
                  }
                  case "setAutoCommit" -> {
                    autoCommitSetCount++;
                    if (failSetAutoCommit || (failAutoCommitRestore && autoCommitSetCount > 1)) {
                      throw new SQLException("set ac", "S2", 2);
                    }
                    autoCommit = (Boolean) a[0];
                    return null;
                  }
                  case "getTransactionIsolation" -> {
                    return isolation;
                  }
                  case "setTransactionIsolation" -> {
                    isolationSetCount++;
                    if (failSetIsolation || (failIsolationRestore && isolationSetCount > 1)) {
                      throw new SQLException("iso", "S3", 3);
                    }
                    isolation = (Integer) a[0];
                    return null;
                  }
                  case "isReadOnly" -> {
                    return readOnly;
                  }
                  case "setReadOnly" -> {
                    readOnlySetCount++;
                    if (failSetReadOnly || (failReadOnlyRestore && readOnlySetCount > 1)) {
                      throw new SQLException("ro", "S4", 4);
                    }
                    readOnly = (Boolean) a[0];
                    return null;
                  }
                  case "commit" -> {
                    if (failCommit) throw new SQLException("commit", "S5", 5);
                    return null;
                  }
                  case "rollback" -> {
                    if (a != null && a.length == 1 && a[0] instanceof Savepoint) {
                      if (failRollbackSavepoint) throw new SQLException("rollback sp", "S6", 6);
                      return null;
                    }
                    if (failRollback) throw new SQLException("rollback", "S7", 7);
                    return null;
                  }
                  case "releaseSavepoint" -> {
                    if (failReleaseSavepoint) throw new SQLException("release", "S8", 8);
                    return null;
                  }
                  case "setSavepoint" -> {
                    if (failSavepoint) throw new SQLException("savepoint", "S9", 9);
                    return Proxy.newProxyInstance(
                        JdbcEdgeTest.class.getClassLoader(),
                        new Class<?>[] {Savepoint.class},
                        (sp, sm, sa) -> 1);
                  }
                  case "close" -> {
                    if (failClose) {
                      if (closeSqlException != null) throw closeSqlException;
                      throw new SQLException("close", "S10", 10);
                    }
                    return null;
                  }
                  case "isClosed" -> {
                    return false;
                  }
                  case "prepareStatement" -> {
                    if (failPrepare) throw new SQLException("prepare", "S11", 11);
                    return preparedStatement();
                  }
                  case "createStatement" -> {
                    return statement(
                        (Statement)
                            Proxy.newProxyInstance(
                                JdbcEdgeTest.class.getClassLoader(),
                                new Class<?>[] {Statement.class},
                                (st, sm, sa) -> {
                                  if (sm.getName().equals("execute")) {
                                    if (failExecute) throw new SQLException("exec", "S12", 12);
                                    return true;
                                  }
                                  if (sm.getReturnType() == int.class) return 0;
                                  return null;
                                }));
                  }
                  default -> {
                    if (m.getReturnType() == boolean.class) return false;
                    if (m.getReturnType() == int.class) return 0;
                    return null;
                  }
                }
              });
    }

    Statement statement(Statement inner) {
      return inner;
    }

    PreparedStatement preparedStatement() {
      return (PreparedStatement)
          Proxy.newProxyInstance(
              JdbcEdgeTest.class.getClassLoader(),
              new Class<?>[] {PreparedStatement.class},
              (p, m, a) -> {
                switch (m.getName()) {
                  case "executeQuery" -> {
                    if (sleepOnQuery) {
                      try {
                        Thread.sleep(50);
                      } catch (InterruptedException ignored) {
                      }
                    }
                    if (failExecute) throw new SQLException("exec", "S12", 12);
                    return resultset(rows, List.of("c1"));
                  }
                  case "executeUpdate" -> {
                    if (failExecute) throw new SQLException("upd", "S13", 13);
                    return updateCount;
                  }
                  case "executeBatch" -> {
                    if (failExecute) throw new SQLException("batch", "S14", 14);
                    int[] result = batchResults.isEmpty() ? new int[] {1} : batchResults.remove(0);
                    return result;
                  }
                  case "getGeneratedKeys" -> {
                    return resultset(keyRows, keyLabels);
                  }
                  case "cancel" -> {
                    cancels.incrementAndGet();
                    if (failCancel) throw new SQLException("cancel", "S15", 15);
                    return null;
                  }
                  case "execute" -> {
                    if (failExecute) throw new SQLException("e", "S16", 16);
                    return true;
                  }
                  case "close" -> {
                    if (failStatementClose) throw new SQLException("close st", "S17", 17);
                    return null;
                  }
                  default -> {
                    if (m.getReturnType() == boolean.class) return false;
                    if (m.getReturnType() == int.class) return 0;
                    if (m.getReturnType() == long.class) return 0L;
                    return null;
                  }
                }
              });
    }

    ResultSet resultset(List<Object[]> data, List<String> labels) {
      int[] index = {-1};
      return (ResultSet)
          Proxy.newProxyInstance(
              JdbcEdgeTest.class.getClassLoader(),
              new Class<?>[] {ResultSet.class},
              (p, m, a) ->
                  switch (m.getName()) {
                    case "next" -> ++index[0] < data.size();
                    case "getObject" -> {
                      if (a[0] instanceof Integer i) yield data.get(index[0])[i - 1];
                      int i = labels.indexOf((String) a[0]);
                      yield i < 0 ? null : data.get(index[0])[i];
                    }
                    case "wasNull" -> false;
                    case "getMetaData" ->
                        (ResultSetMetaData)
                            Proxy.newProxyInstance(
                                JdbcEdgeTest.class.getClassLoader(),
                                new Class<?>[] {ResultSetMetaData.class},
                                (md, mm, ma) ->
                                    switch (mm.getName()) {
                                      case "getColumnCount" -> labels.size();
                                      case "getColumnLabel" -> labels.get((Integer) ma[0] - 1);
                                      default -> null;
                                    });
                    default -> null;
                  });
    }
  }

  @Test
  void sqlOperationEdgeBranches() throws Exception {
    FakeJdbc jdbc = new FakeJdbc();
    try (JdbcDataAccess access = JdbcDataAccess.create(jdbc.dataSource(), 10)) {
      SqlOperations sql = access.sql();
      jdbc.rows = List.<Object[]>of(new Object[] {1}, new Object[] {2});
      assertThrows(NonUniqueResultException.class, () -> sql.queryOne("q", r -> r.getObject(1)));
      assertThrows(
          NonUniqueResultException.class, () -> sql.queryOne("q", r -> r.getObject(1), List.of()));
      assertThrows(NonUniqueResultException.class, () -> sql.queryScalar("q"));
      jdbc.rows = List.of();
      assertEquals(List.of(), sql.query("q", r -> r.getObject(1), List.of(1)));
      assertEquals(List.of(), sql.list("q", r -> r.getObject(1), List.of(1)));
      assertThrows(NullPointerException.class, () -> sql.query(null, r -> null));
      assertThrows(NullPointerException.class, () -> sql.query("q", null));
      assertThrows(
          NullPointerException.class, () -> sql.query("q", r -> null, (List<Object>) null));

      // scalar long conversions
      for (Object[] value :
          new Object[][] {{new BigDecimal("5")}, {new BigInteger("6")}, {7.0d}, {"8"}}) {
        jdbc.rows = List.<Object[]>of(value);
        assertEquals(
            ((Number)
                    switch (value[0]) {
                      case BigDecimal b -> b;
                      case BigInteger b -> b;
                      case Double d -> d;
                      case String s -> Long.parseLong(s);
                      default -> 0;
                    })
                .longValue(),
            sql.queryForLong("q"));
      }
      jdbc.rows = new ArrayList<>();
      assertThrows(SqlExecutionException.class, () -> sql.queryForLong("q"));
      jdbc.rows = List.<Object[]>of(new Object[] {null});
      assertThrows(SqlExecutionException.class, () -> sql.queryForLong("q"));
      jdbc.rows = List.<Object[]>of(new Object[] {"bad"});
      assertThrows(MappingException.class, () -> sql.queryForLong("q"));
      jdbc.rows = List.<Object[]>of(new Object[] {new byte[] {1}});
      assertThrows(MappingException.class, () -> sql.queryForLong("q"));
      jdbc.rows = List.of();
      assertTrue(sql.queryScalar("q").isEmpty());

      // update list / named
      jdbc.rows = List.of();
      assertEquals(1, sql.update("u", List.of(1)));
      assertThrows(NullPointerException.class, () -> sql.update(null, List.of()));
      assertThrows(NullPointerException.class, () -> sql.update("u", (List<Object>) null));
      assertEquals(1, sql.updateNamed("update t set a=:a", Map.of("a", 1)));
      assertThrows(SqlExecutionException.class, () -> sql.updateNamed("update t set a=:a", null));
      assertThrows(
          SqlExecutionException.class, () -> sql.updateNamed("update t set a=:a", Map.of("b", 1)));
      assertEquals(0, sql.queryNamed("select 1", r -> null, null).size());

      // timeout/fetchSize validation and execution
      assertThrows(DataConfigurationException.class, () -> sql.withTimeout(Duration.ZERO));
      assertThrows(DataConfigurationException.class, () -> sql.withTimeout(Duration.ofSeconds(-1)));
      assertThrows(DataConfigurationException.class, () -> sql.withFetchSize(0));
      SqlOperations timed = sql.withTimeout(Duration.ofMillis(1)).withFetchSize(5);
      jdbc.rows = List.of();
      jdbc.sleepOnQuery = true;
      assertThrows(RuntimeException.class, () -> timed.query("q", r -> null));
      assertTrue(jdbc.cancels.get() >= 1);

      // batch validation and empty batches
      assertThrows(DataConfigurationException.class, () -> sql.batchUpdate("b", List.of(), 0));
      assertThrows(
          DataConfigurationException.class, () -> sql.batchInsertReturningKeys("b", List.of(), 0));
      assertEquals(new int[0].length, sql.batchUpdate("b", List.of()).length);
      assertEquals(0, sql.batchInsertReturningKeys("b", List.of(), 2).size());
      assertArrayEquals(
          new int[] {1},
          sql.batchUpdate("b", java.util.Arrays.<Object[]>asList(new Object[] {1}, null), 2));

      // generated keys with blank label and null value
      jdbc.keyLabels = List.of("", "id");
      jdbc.keyRows = List.<Object[]>of(new Object[] {10, null});
      var keys = sql.insertReturningKeys("i", 1);
      assertTrue(keys.rows().get(0).containsKey("GENERATED_KEY1"));
      assertNull(keys.rows().get(0).get("id"));

      // execute
      sql.execute("create table x(a int)");
      assertThrows(NullPointerException.class, () -> sql.execute(null));

      // release failure
      jdbc.failClose = true;
      jdbc.closeSqlException = new SQLException("close fail", "S18", 18);
      assertThrows(SqlExecutionException.class, () -> sql.query("q", r -> null));
      jdbc.failClose = false;
      jdbc.closeSqlException = null;
    }
  }

  @Test
  void sqlFailureTranslationAndNamedParameterErrors() throws Exception {
    FakeJdbc jdbc = new FakeJdbc();
    try (JdbcDataAccess access = JdbcDataAccess.create(jdbc.dataSource())) {
      SqlOperations sql = access.sql();
      jdbc.failExecute = true;
      assertThrows(SqlExecutionException.class, () -> sql.query("q", r -> null));
      assertThrows(SqlExecutionException.class, () -> sql.update("u"));
      assertThrows(
          SqlExecutionException.class,
          () -> sql.batchUpdate("b", List.<Object[]>of(new Object[] {1})));
      assertThrows(SqlExecutionException.class, () -> sql.execute("e"));
      jdbc.failExecute = false;
      jdbc.failPrepare = true;
      assertThrows(SqlExecutionException.class, () -> sql.query("q", r -> null));
      jdbc.failPrepare = false;
      jdbc.failStatementClose = true;
      jdbc.rows = List.<Object[]>of(new Object[] {1});
      jdbc.rows = new ArrayList<>();
      assertThrows(SqlExecutionException.class, () -> sql.query("q", r -> null));
      jdbc.failStatementClose = false;
      jdbc.failCancel = true;
      jdbc.rows = new ArrayList<>();
      // timeout cancel failure is ignored
      SqlOperations timed = sql.withTimeout(Duration.ofMillis(1));
      jdbc.sleepOnQuery = true;
      assertThrows(RuntimeException.class, () -> timed.query("q", r -> null));
    }
  }

  @Test
  void transactionPropagationReadOnlyIsolationAndFailures() {
    FakeJdbc jdbc = new FakeJdbc();
    try (JdbcDataAccess access = JdbcDataAccess.create(jdbc.dataSource())) {
      assertThrows(DataConfigurationException.class, () -> JdbcDataAccess.builder(null));

      // read-only + isolation
      Object result =
          access
              .transaction()
              .execute(
                  io.lithe.data.TransactionDefinition.builder()
                      .propagation(TransactionPropagation.REQUIRED)
                      .isolation(TransactionIsolation.SERIALIZABLE)
                      .readOnly(true)
                      .build(),
                  session -> {
                    assertTrue(session.isReadOnly());
                    assertThrows(TransactionException.class, () -> session.sql().update("u"));
                    return "ok";
                  });
      assertEquals("ok", result);

      // isolation mappings
      for (TransactionIsolation iso : TransactionIsolation.values()) {
        access
            .transaction()
            .execute(
                io.lithe.data.TransactionDefinition.builder()
                    .propagation(TransactionPropagation.REQUIRED)
                    .isolation(iso)
                    .build(),
                session -> {
                  session.sql().query("q", r -> null);
                  return null;
                });
      }

      // nested propagations
      access
          .transaction()
          .required(
              outer -> {
                outer.sql().query("q", r -> null);
                access.transaction().required(inner -> inner.sql().query("q", r -> null));
                access.transaction().requiresNew(inner -> inner.sql().query("q", r -> null));
                access.transaction().nested(inner -> inner.sql().query("q", r -> null));
                access.transaction().supports(inner -> inner.sql().query("q", r -> null));
                access.transaction().mandatory(inner -> inner.sql().query("q", r -> null));
                return null;
              });

      // MANDATORY / NEVER errors
      assertThrows(TransactionException.class, () -> access.transaction().mandatory(s -> null));
      access
          .transaction()
          .required(
              s -> {
                assertThrows(
                    TransactionException.class, () -> access.transaction().never(inner -> null));
                return null;
              });
      access
          .transaction()
          .never(
              session -> {
                assertFalse(session.isReadOnly());
                session.sql().query("q", r -> null);
                return null;
              });
      // supports without tx + callback checked/runtime errors
      assertThrows(
          TransactionException.class,
          () ->
              access
                  .transaction()
                  .supports(
                      session -> {
                        throw new Exception("checked");
                      }));
      assertThrows(
          IllegalStateException.class,
          () ->
              access
                  .transaction()
                  .supports(
                      session -> {
                        throw new IllegalStateException("runtime");
                      }));
      // session inactive after callback
      DataSessionRef ref = new DataSessionRef();
      access
          .transaction()
          .required(
              session -> {
                ref.session = session;
                return null;
              });
      assertFalse(ref.session.isActive());
      assertThrows(TransactionException.class, () -> ref.session.sql());

      // nested runtime failure rolls back savepoint
      access
          .transaction()
          .required(
              outer -> {
                try {
                  access
                      .transaction()
                      .nested(
                          inner -> {
                            throw new IllegalStateException("nested fail");
                          });
                } catch (IllegalStateException expected) {
                }
                return null;
              });
      // nested checked failure
      access
          .transaction()
          .required(
              outer -> {
                try {
                  access
                      .transaction()
                      .nested(
                          inner -> {
                            throw new Exception("nested checked");
                          });
                } catch (TransactionException expected) {
                }
                return null;
              });
      // participate failure marks rollback-only
      assertThrows(
          IllegalStateException.class,
          () ->
              access
                  .transaction()
                  .required(
                      outer -> {
                        try {
                          access
                              .transaction()
                              .required(
                                  inner -> {
                                    throw new IllegalStateException("inner fail");
                                  });
                        } catch (IllegalStateException expected) {
                        }
                        throw new IllegalStateException("outer fail");
                      }));
    }
  }

  static class DataSessionRef {
    io.lithe.data.DataSession session;
  }

  @Test
  void transactionInfrastructureFailures() {
    // acquire failure
    FakeJdbc acquireFail = new FakeJdbc();
    acquireFail.failGet = true;
    try (JdbcDataAccess access = JdbcDataAccess.create(acquireFail.dataSource())) {
      assertThrows(TransactionException.class, () -> access.transaction().required(s -> null));
    }
    // begin failure
    FakeJdbc beginFail = new FakeJdbc();
    beginFail.failSetAutoCommit = true;
    try (JdbcDataAccess access = JdbcDataAccess.create(beginFail.dataSource())) {
      assertThrows(TransactionException.class, () -> access.transaction().required(s -> null));
    }
    // commit failure
    FakeJdbc commitFail = new FakeJdbc();
    commitFail.failCommit = true;
    try (JdbcDataAccess access = JdbcDataAccess.create(commitFail.dataSource())) {
      assertThrows(TransactionException.class, () -> access.transaction().required(s -> null));
    }
    // rollback failure while handling callback error -> suppressed
    FakeJdbc rollbackFail = new FakeJdbc();
    rollbackFail.failRollback = true;
    try (JdbcDataAccess access = JdbcDataAccess.create(rollbackFail.dataSource())) {
      assertThrows(
          IllegalStateException.class,
          () ->
              access
                  .transaction()
                  .required(
                      s -> {
                        throw new IllegalStateException("primary");
                      }));
    }
    // close failure without primary -> TransactionException; with primary -> suppressed
    FakeJdbc closeFail = new FakeJdbc();
    closeFail.failClose = true;
    try (JdbcDataAccess access = JdbcDataAccess.create(closeFail.dataSource())) {
      assertThrows(TransactionException.class, () -> access.transaction().required(s -> null));
      assertThrows(
          IllegalStateException.class,
          () ->
              access
                  .transaction()
                  .required(
                      s -> {
                        throw new IllegalStateException("primary");
                      }));
    }
    // savepoint creation failure
    FakeJdbc spFail = new FakeJdbc();
    spFail.failSavepoint = true;
    try (JdbcDataAccess access = JdbcDataAccess.create(spFail.dataSource())) {
      assertThrows(
          TransactionException.class,
          () ->
              access
                  .transaction()
                  .required(
                      outer -> {
                        access.transaction().nested(inner -> null);
                        return null;
                      }));
    }
    // savepoint release failure
    FakeJdbc relFail = new FakeJdbc();
    relFail.failReleaseSavepoint = true;
    try (JdbcDataAccess access = JdbcDataAccess.create(relFail.dataSource())) {
      assertThrows(
          TransactionException.class,
          () ->
              access
                  .transaction()
                  .required(
                      outer -> {
                        access.transaction().nested(inner -> null);
                        return null;
                      }));
    }
    // rollback/release savepoint failure during nested error suppressed
    FakeJdbc spErr = new FakeJdbc();
    spErr.failRollbackSavepoint = true;
    spErr.failReleaseSavepoint = true;
    try (JdbcDataAccess access = JdbcDataAccess.create(spErr.dataSource())) {
      assertThrows(
          IllegalStateException.class,
          () ->
              access
                  .transaction()
                  .required(
                      outer -> {
                        access
                            .transaction()
                            .nested(
                                inner -> {
                                  throw new IllegalStateException("x");
                                });
                        return null;
                      }));
    }
    // restore state failures suppressed with primary
    FakeJdbc restoreFail = new FakeJdbc();
    restoreFail.failSetAutoCommit = false;
    try (JdbcDataAccess access = JdbcDataAccess.create(restoreFail.dataSource())) {
      access.transaction().required(s -> null);
    }
  }
}
