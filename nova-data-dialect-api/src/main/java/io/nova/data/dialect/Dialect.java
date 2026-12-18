package io.nova.data.dialect;

/** Database dialect boundary for SQL and capability differences. */
public interface Dialect {

  String name();

  /** Validates and quotes an SQL identifier (not a value). */
  String quoteIdentifier(String identifier);

  /** Appends dialect pagination to a SELECT SQL statement. */
  String paginate(String sql, long limit, long offset);

  /** Escapes LIKE wildcard characters in a literal pattern value. */
  String escapeLike(String literal);

  String forUpdateClause();

  String forShareClause();

  DialectCapabilities capabilities();
}
