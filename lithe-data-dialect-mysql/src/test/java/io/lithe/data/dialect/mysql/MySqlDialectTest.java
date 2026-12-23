package io.lithe.data.dialect.mysql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.DataConfigurationException;
import io.lithe.data.TransactionIsolation;
import org.junit.jupiter.api.Test;

class MySqlDialectTest {

  private final MySqlDialect dialect = MySqlDialect.INSTANCE;

  @Test
  void quotesIdentifiersPaginatesEscapesAndDescribesCapabilities() {
    assertEquals("MySQL", dialect.name());
    assertEquals("`users`", dialect.quoteIdentifier("users"));
    assertEquals("`user_id`", dialect.quoteIdentifier("user_id"));
    assertThrows(
        IllegalArgumentException.class, () -> dialect.quoteIdentifier("users; drop table x"));
    assertThrows(IllegalArgumentException.class, () -> dialect.quoteIdentifier("1bad"));
    assertThrows(IllegalArgumentException.class, () -> dialect.quoteIdentifier("a`b"));
    assertEquals(
        "SELECT * FROM users LIMIT 10 OFFSET 20",
        dialect.paginate("SELECT * FROM users;   ", 10, 20));
    assertEquals("SELECT 1 LIMIT 0 OFFSET 0", dialect.paginate("SELECT 1", 0, 0));
    assertThrows(IllegalArgumentException.class, () -> dialect.paginate("SELECT 1", -1, 0));
    assertThrows(IllegalArgumentException.class, () -> dialect.paginate(" ", 1, 0));
    assertEquals("100\\%\\_", dialect.escapeLike("100%_"));
    assertEquals("FOR UPDATE", dialect.forUpdateClause());
    assertEquals("FOR SHARE", dialect.forShareClause());
    assertTrue(dialect.capabilities().streaming());
    assertTrue(dialect.capabilities().batchGeneratedKeys());
    assertTrue(
        dialect.capabilities().supportedIsolations().contains(TransactionIsolation.READ_COMMITTED));
    assertTrue(!dialect.capabilities().returningClause());
  }

  @Test
  void configuresStreamingParametersInJdbcUrl() {
    assertEquals(
        "jdbc:mysql://localhost:3306/lithe_data_test?useCursorFetch=true&useServerPrepStmts=true&rewriteBatchedStatements=true",
        MySqlDataSources.configureStreamingUrl("jdbc:mysql://localhost:3306/lithe_data_test"));
    String configured =
        MySqlDataSources.configureStreamingUrl(
            "jdbc:mysql://localhost/db?useSSL=false&useCursorFetch=false&useServerPrepStmts=false");
    assertTrue(configured.contains("useCursorFetch=true"));
    assertTrue(configured.contains("useServerPrepStmts=true"));
    assertTrue(configured.contains("useSSL=false"));
    assertTrue(!configured.contains("useCursorFetch=false"));
    assertThrows(
        DataConfigurationException.class,
        () -> MySqlDataSources.configureStreamingUrl("jdbc:postgresql://localhost/db"));
  }
}
