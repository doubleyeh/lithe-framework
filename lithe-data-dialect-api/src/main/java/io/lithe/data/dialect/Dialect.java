package io.lithe.data.dialect;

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

  /**
   * Returns a statement that fetches the next value of a named sequence, used by {@code
   * GenerationType.SEQUENCE}. Dialects without sequence support may leave the default
   * implementation, which throws {@link UnsupportedOperationException}.
   */
  default String sequenceNextValSql(String sequenceName) {
    throw new UnsupportedOperationException(
        "SEQUENCE generation is not supported by dialect " + name());
  }

  DialectCapabilities capabilities();
}
