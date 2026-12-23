package io.nova.data.dialect.postgresql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.nova.data.TransactionIsolation;
import org.junit.jupiter.api.Test;

class PostgreSqlDialectTest {

  private final PostgreSqlDialect dialect = PostgreSqlDialect.INSTANCE;

  @Test
  void quotesIdentifiersAndPaginates() {
    assertEquals("PostgreSQL", dialect.name());
    assertEquals("\"users\"", dialect.quoteIdentifier("users"));
    assertThrows(IllegalArgumentException.class, () -> dialect.quoteIdentifier("bad name"));
    assertThrows(IllegalArgumentException.class, () -> dialect.quoteIdentifier("a;drop"));
    assertEquals("SELECT * FROM t LIMIT 10 OFFSET 5",
        dialect.paginate("SELECT * FROM t;", 10, 5));
    assertThrows(IllegalArgumentException.class, () -> dialect.paginate(" ", 1, 0));
    assertThrows(IllegalArgumentException.class, () -> dialect.paginate("SELECT 1", -1, 0));
  }

  @Test
  void escapesLikeAndProvidesClauses() {
    assertEquals("a\\\\\\%\\_b", dialect.escapeLike("a\\%_b"));
    assertEquals("FOR UPDATE", dialect.forUpdateClause());
    assertEquals("FOR SHARE", dialect.forShareClause());
    assertTrue(dialect.capabilities().returningClause());
    assertTrue(dialect.capabilities().supportedIsolations()
        .contains(TransactionIsolation.SERIALIZABLE));
  }

  @Test
  void generatesSequenceNextValSql() {
    assertEquals("SELECT nextval('users_id_seq')", dialect.sequenceNextValSql("users_id_seq"));
    assertThrows(IllegalArgumentException.class, () -> dialect.sequenceNextValSql("bad;seq"));
    assertThrows(IllegalArgumentException.class, () -> dialect.sequenceNextValSql(null));
  }
}
