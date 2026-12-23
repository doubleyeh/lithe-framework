package io.lithe.data.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.TransactionException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.List;
import org.junit.jupiter.api.Test;

class JdbcMoreEdgesTest {

  @Test
  void savepointOperationFailuresWrapSqlException() {
    Connection failing =
        (Connection)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {Connection.class},
                (p, m, a) -> {
                  if (m.getName().equals("setSavepoint")
                      || m.getName().equals("rollback")
                      || m.getName().equals("releaseSavepoint")) {
                    throw new SQLException("fail", "S1", 1);
                  }
                  if (m.getReturnType() == boolean.class) return false;
                  return null;
                });
    JdbcDataAccess.TxContext ctx =
        new JdbcDataAccess.TxContext(failing, null, null, 0, null, false);
    JdbcDataSession session = new JdbcDataSession(null, ctx);
    TransactionException e1 =
        assertThrows(TransactionException.class, () -> session.createSavepoint("sp"));
    assertEquals("failed to create savepoint", e1.getMessage());
    Savepoint savepoint =
        (Savepoint)
            Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {Savepoint.class}, (p, m, a) -> 1);
    ctx.savepoints.put("sp", savepoint);
    assertEquals(
        "failed to roll back savepoint",
        assertThrows(TransactionException.class, () -> session.rollbackToSavepoint("sp"))
            .getMessage());
    assertEquals(
        "failed to release savepoint",
        assertThrows(TransactionException.class, () -> session.releaseSavepoint("sp"))
            .getMessage());
  }

  @Test
  void queryOneWithListParametersAndNamedSqlParserQuotes() {
    JdbcEdgeTest.FakeJdbc jdbc = new JdbcEdgeTest.FakeJdbc();
    jdbc.rows = List.<Object[]>of(new Object[] {7});
    try (JdbcDataAccess access = JdbcDataAccess.create(jdbc.dataSource())) {
      SqlOperationsHelper.use(access.sql());
      assertEquals(
          7, access.sql().queryOne("select 1", r -> r.getObject(1), List.of(1)).orElseThrow());
    }
    String sql = "select \"a:b\", " + ((char) 96) + "c:d" + ((char) 96) + ", :x";
    NamedSqlParser.ParsedSql parsed = NamedSqlParser.parse(sql);
    assertEquals(List.of("x"), parsed.names());
    assertTrue(parsed.sql().endsWith("?"));
  }

  static final class SqlOperationsHelper {
    static void use(Object sql) {}
  }
}
