package io.lithe.data.dialect.postgresql;

import io.lithe.data.TransactionIsolation;
import io.lithe.data.dialect.Dialect;
import io.lithe.data.dialect.DialectCapabilities;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** PostgreSQL 12+ dialect implementation with SEQUENCE support. */
public final class PostgreSqlDialect implements Dialect {

  public static final PostgreSqlDialect INSTANCE = new PostgreSqlDialect();

  private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_$]*");

  private static final DialectCapabilities CAPABILITIES =
      new DialectCapabilities(
          true,
          true,
          true,
          true,
          true,
          Set.of(
              TransactionIsolation.READ_UNCOMMITTED,
              TransactionIsolation.READ_COMMITTED,
              TransactionIsolation.REPEATABLE_READ,
              TransactionIsolation.SERIALIZABLE));

  public PostgreSqlDialect() {}

  @Override
  public String name() {
    return "PostgreSQL";
  }

  @Override
  public String quoteIdentifier(String identifier) {
    if (identifier == null || !IDENTIFIER.matcher(identifier).matches()) {
      throw new IllegalArgumentException("invalid SQL identifier: " + identifier);
    }
    return "\"" + identifier + "\"";
  }

  @Override
  public String paginate(String sql, long limit, long offset) {
    if (sql == null || sql.isBlank()) {
      throw new IllegalArgumentException("sql must not be blank");
    }
    if (limit < 0 || offset < 0) {
      throw new IllegalArgumentException("limit and offset must not be negative");
    }
    String trimmed = sql.stripTrailing();
    while (trimmed.endsWith(";")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1).stripTrailing();
    }
    return trimmed + " LIMIT " + limit + " OFFSET " + offset;
  }

  @Override
  public String escapeLike(String literal) {
    if (literal == null) throw new IllegalArgumentException("literal must not be null");
    return literal.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }

  @Override
  public String forUpdateClause() {
    return "FOR UPDATE";
  }

  @Override
  public String forShareClause() {
    return "FOR SHARE";
  }

  @Override
  public String sequenceNextValSql(String sequenceName) {
    if (sequenceName == null || !IDENTIFIER.matcher(sequenceName).matches()) {
      throw new IllegalArgumentException("invalid sequence name: " + sequenceName);
    }
    return "SELECT nextval('" + sequenceName.toLowerCase(Locale.ROOT) + "')";
  }

  @Override
  public DialectCapabilities capabilities() {
    return CAPABILITIES;
  }
}
