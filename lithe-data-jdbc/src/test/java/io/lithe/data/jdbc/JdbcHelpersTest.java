package io.lithe.data.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.ParameterBinder;
import io.lithe.data.SqlExecutionException;
import io.lithe.data.SqlParameter;
import io.lithe.data.TransactionException;
import io.lithe.data.TypeHandler;
import io.lithe.data.TypeHandlerRegistry;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JdbcHelpersTest {

  enum Color {
    RED
  }

  static final class RecordingStatement {
    final List<String> calls = new ArrayList<>();
    boolean fail;

    PreparedStatement proxy() {
      return (PreparedStatement)
          Proxy.newProxyInstance(
              JdbcHelpersTest.class.getClassLoader(),
              new Class<?>[] {PreparedStatement.class},
              (p, m, a) -> {
                if (fail) throw new SQLException("boom", "42000", 1);
                calls.add(m.getName() + ":" + (a == null ? "" : java.util.Arrays.deepToString(a)));
                if (m.getReturnType() == boolean.class) return false;
                if (m.getReturnType() == int.class) return 0;
                if (m.getReturnType() == long.class) return 0L;
                return null;
              });
    }
  }

  @Test
  void namedSqlParserHandlesQuotesCommentsAndCasts() {
    String sql =
        "select :a, ':not', xy, a::int, :b_1 /* :c */ -- :d\n # :e, :f2\n, :f3 from t where x = :x9";
    NamedSqlParser.ParsedSql parsed = NamedSqlParser.parse(sql);
    assertEquals(
        "select ?, ':not', xy, a::int, ? /* :c */ -- :d\n # :e, :f2\n, ? from t where x = ?",
        parsed.sql());
    assertEquals(List.of("a", "b_1", "f3", "x9"), parsed.names());
  }

  @Test
  void namedSqlParserKeepsUnquotedColonAndEscapes() {
    NamedSqlParser.ParsedSql p = NamedSqlParser.parse("select :, :1, :bad-");
    assertEquals("select :, :1, ?-", p.sql());
    assertEquals(List.of("bad"), p.names());
    NamedSqlParser.ParsedSql dash = NamedSqlParser.parse("select 1--comment\n, :x");
    assertEquals(List.of("x"), dash.names());
    NamedSqlParser.ParsedSql quoted = NamedSqlParser.parse("select 'a''b', :y");
    assertEquals(List.of("y"), quoted.names());
  }

  @Test
  void jdbcTypesBindVariants() throws Exception {
    RecordingStatement stmt = new RecordingStatement();
    JdbcTypes.bind(stmt.proxy(), 1, null, null);
    assertTrue(stmt.calls.get(0).startsWith("setObject:"));
    UUID uuid = UUID.randomUUID();
    JdbcTypes.bind(stmt.proxy(), 1, uuid, null);
    assertTrue(stmt.calls.get(1).startsWith("setString:"));
    Instant instant = Instant.parse("2026-01-02T03:04:05Z");
    JdbcTypes.bind(stmt.proxy(), 1, instant, null);
    assertTrue(stmt.calls.get(2).startsWith("setTimestamp:"));
    OffsetDateTime offset = OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC);
    JdbcTypes.bind(stmt.proxy(), 1, offset, null);
    assertTrue(stmt.calls.get(3).startsWith("setTimestamp:"));
    JdbcTypes.bind(stmt.proxy(), 1, Color.RED, null);
    assertTrue(stmt.calls.get(4).startsWith("setString:"));
    JdbcTypes.bind(stmt.proxy(), 1, 42, null);
    assertTrue(stmt.calls.get(5).startsWith("setObject:"));

    TypeHandlerRegistry registry = new TypeHandlerRegistry();
    registry.register(
        StringBuilder.class,
        new TypeHandler<StringBuilder>() {
          @Override
          public StringBuilder read(io.lithe.data.ResultRow row, String column) {
            return new StringBuilder(row.getString(column));
          }

          @Override
          public void bind(ParameterBinder binder, StringBuilder value) {
            binder.bind(value.toString());
          }
        });
    JdbcTypes.bind(stmt.proxy(), 1, new StringBuilder("custom"), registry);
    assertTrue(stmt.calls.get(6).contains("custom"));

    JdbcTypes.bindParameter(stmt.proxy(), 1, SqlParameter.of("v"), registry);
    assertTrue(stmt.calls.get(7).startsWith("setObject:"));
    JdbcTypes.bindParameter(
        stmt.proxy(), 1, SqlParameter.of("v", java.sql.Types.VARCHAR), registry);
    assertTrue(stmt.calls.get(8).startsWith("setObject:"));
    JdbcTypes.bindParameter(stmt.proxy(), 1, SqlParameter.ofNull(java.sql.Types.VARCHAR), registry);
    assertTrue(stmt.calls.get(9).startsWith("setNull:"));
    JdbcTypes.bindParameter(
        stmt.proxy(),
        1,
        SqlParameter.of(
            new StringBuilder("h"),
            new TypeHandler<StringBuilder>() {
              @Override
              public StringBuilder read(io.lithe.data.ResultRow row, String column) {
                return null;
              }

              @Override
              public void bind(ParameterBinder binder, StringBuilder value) {
                binder.bind("handler");
              }
            }),
        registry);
    assertTrue(stmt.calls.get(10).contains("handler"));
    JdbcTypes.bindParameter(stmt.proxy(), 1, "plain", registry);
    assertTrue(stmt.calls.get(11).startsWith("setObject:"));
  }

  @Test
  void parameterBinderBindsAndWrapsErrors() {
    RecordingStatement stmt = new RecordingStatement();
    JdbcParameterBinder binder = new JdbcParameterBinder(stmt.proxy(), 1);
    binder.bind("x");
    binder.bind("y", java.sql.Types.VARCHAR);
    binder.bind(null, java.sql.Types.VARCHAR);
    binder.bindNull(java.sql.Types.VARCHAR);
    assertEquals(4, stmt.calls.size());

    RecordingStatement failing = new RecordingStatement();
    failing.fail = true;
    JdbcParameterBinder bad = new JdbcParameterBinder(failing.proxy(), 1);
    assertThrows(SqlExecutionException.class, () -> bad.bind("x"));
    assertThrows(SqlExecutionException.class, () -> bad.bind("x", 1));
    assertThrows(SqlExecutionException.class, () -> bad.bindNull(1));
  }

  @Test
  void dataSessionSavepointOperations() {
    List<String> actions = new ArrayList<>();
    Savepoint sp =
        (Savepoint)
            Proxy.newProxyInstance(
                JdbcHelpersTest.class.getClassLoader(),
                new Class<?>[] {Savepoint.class},
                (p, m, a) -> 1);
    Connection connection =
        (Connection)
            Proxy.newProxyInstance(
                JdbcHelpersTest.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                (p, m, a) -> {
                  actions.add(m.getName());
                  if (m.getName().equals("setSavepoint")) return sp;
                  if (m.getReturnType() == boolean.class) return false;
                  return null;
                });
    JdbcDataAccess.TxContext ctx =
        new JdbcDataAccess.TxContext(connection, null, null, 0, null, false);
    JdbcDataSession session = new JdbcDataSession(null, ctx);
    assertTrue(session.isActive());
    assertFalse(session.isReadOnly());
    session.createSavepoint("sp1");
    assertThrows(TransactionException.class, () -> session.createSavepoint("sp1"));
    assertThrows(TransactionException.class, () -> session.createSavepoint(" "));
    session.rollbackToSavepoint("sp1");
    session.releaseSavepoint("sp1");
    assertThrows(TransactionException.class, () -> session.rollbackToSavepoint("missing"));
    assertThrows(TransactionException.class, () -> session.releaseSavepoint("missing"));
    assertThrows(NullPointerException.class, () -> session.createSavepoint(null));
    ctx.active = false;
    assertFalse(session.isActive());
    assertThrows(TransactionException.class, session::sql);
    assertThrows(TransactionException.class, () -> session.createSavepoint("x"));
  }
}
