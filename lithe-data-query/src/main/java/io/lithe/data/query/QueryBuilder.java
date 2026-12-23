package io.lithe.data.query;

import io.lithe.data.dialect.Dialect;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** Native SQL builder with validated identifiers, parameterized values and dialect pagination. */
public final class QueryBuilder {

  private enum Kind {
    SELECT,
    INSERT,
    UPDATE,
    DELETE
  }

  private final Dialect dialect;
  private final Kind kind;
  private final List<String> selectColumns = new ArrayList<>();
  private final List<String> insertColumns = new ArrayList<>();
  private final List<String> updateSets = new ArrayList<>();
  private String table;
  private final List<String> joins = new ArrayList<>();
  private final List<String> whereClauses = new ArrayList<>();
  private final List<String> havingClauses = new ArrayList<>();
  private final List<String> groupBy = new ArrayList<>();
  private final List<String> orderBy = new ArrayList<>();
  private final List<Object> params = new ArrayList<>();
  private String connector = "AND";
  private boolean distinct;
  private Long limit;
  private Long offset;

  private QueryBuilder(Dialect dialect, Kind kind) {
    this.dialect = Objects.requireNonNull(dialect, "dialect");
    this.kind = kind;
  }

  public static QueryBuilder select(Dialect dialect, String... columns) {
    QueryBuilder builder = new QueryBuilder(dialect, Kind.SELECT);
    Objects.requireNonNull(columns, "columns");
    for (String column : columns) {
      if (column.equalsIgnoreCase("COUNT(*)")) builder.selectColumns.add("COUNT(*)");
      else builder.selectColumns.add(builder.quotePath(column));
    }
    return builder;
  }

  public QueryBuilder selectColumn(String column) {
    require(Kind.SELECT);
    selectColumns.add(quotePath(Objects.requireNonNull(column, "column")));
    return this;
  }

  public QueryBuilder selectAliased(String column, String alias) {
    require(Kind.SELECT);
    selectColumns.add(
        quotePath(Objects.requireNonNull(column, "column"))
            + " AS "
            + quoteIdentifier(Objects.requireNonNull(alias, "alias")));
    return this;
  }

  public static QueryBuilder insertInto(Dialect dialect, String table) {
    QueryBuilder builder = new QueryBuilder(dialect, Kind.INSERT);
    builder.table = builder.quoteIdentifier(table);
    return builder;
  }

  public static QueryBuilder update(Dialect dialect, String table) {
    QueryBuilder builder = new QueryBuilder(dialect, Kind.UPDATE);
    builder.table = builder.quoteIdentifier(table);
    return builder;
  }

  public static QueryBuilder deleteFrom(Dialect dialect, String table) {
    QueryBuilder builder = new QueryBuilder(dialect, Kind.DELETE);
    builder.table = builder.quoteIdentifier(table);
    return builder;
  }

  public QueryBuilder distinct() {
    require(Kind.SELECT);
    this.distinct = true;
    return this;
  }

  public QueryBuilder from(String table) {
    require(Kind.SELECT);
    this.table = quoteIdentifier(table);
    return this;
  }

  public QueryBuilder from(String table, String alias) {
    require(Kind.SELECT);
    this.table = quoteIdentifier(table) + " " + quoteIdentifier(alias);
    return this;
  }

  public QueryBuilder join(String joinTable, String leftColumn, String rightColumn) {
    require(Kind.SELECT);
    joins.add(
        " JOIN "
            + quoteIdentifier(joinTable)
            + " ON "
            + quotePath(leftColumn)
            + " = "
            + quotePath(rightColumn));
    return this;
  }

  public QueryBuilder leftJoin(String joinTable, String leftColumn, String rightColumn) {
    require(Kind.SELECT);
    joins.add(
        " LEFT JOIN "
            + quoteIdentifier(joinTable)
            + " ON "
            + quotePath(leftColumn)
            + " = "
            + quotePath(rightColumn));
    return this;
  }

  public QueryBuilder leftJoin(
      String joinTable, String alias, String leftColumn, String rightColumn) {
    require(Kind.SELECT);
    joins.add(
        " LEFT JOIN "
            + quoteIdentifier(joinTable)
            + " "
            + quoteIdentifier(alias)
            + " ON "
            + quotePath(leftColumn)
            + " = "
            + quotePath(rightColumn));
    return this;
  }

  public QueryBuilder column(String column, Object value) {
    require(Kind.INSERT);
    insertColumns.add(quoteIdentifier(column));
    params.add(value);
    return this;
  }

  public QueryBuilder set(String column, Object value) {
    require(Kind.UPDATE);
    updateSets.add(quoteIdentifier(column) + " = ?");
    params.add(value);
    return this;
  }

  public Where where(String column) {
    return new Where(column, false);
  }

  public Where andWhere(String column) {
    connector = "AND";
    return new Where(column, false);
  }

  public Where orWhere(String column) {
    connector = "OR";
    return new Where(column, false);
  }

  public Where having(String column) {
    return new Where(column, true);
  }

  public QueryBuilder groupBy(String... columns) {
    require(Kind.SELECT);
    for (String column : columns) groupBy.add(quotePath(column));
    return this;
  }

  public QueryBuilder orderByAsc(String column) {
    require(Kind.SELECT);
    orderBy.add(quotePath(column) + " ASC");
    return this;
  }

  public QueryBuilder orderByDesc(String column) {
    require(Kind.SELECT);
    orderBy.add(quotePath(column) + " DESC");
    return this;
  }

  public QueryBuilder limit(long limit) {
    require(Kind.SELECT);
    if (limit < 0) throw new IllegalArgumentException("limit must not be negative");
    this.limit = limit;
    return this;
  }

  public QueryBuilder offset(long offset) {
    require(Kind.SELECT);
    if (offset < 0) throw new IllegalArgumentException("offset must not be negative");
    this.offset = offset;
    return this;
  }

  public SqlQuery build() {
    StringBuilder sql = new StringBuilder();
    switch (kind) {
      case SELECT -> {
        if (selectColumns.isEmpty()) selectColumns.add("*");
        sql.append("SELECT ")
            .append(distinct ? "DISTINCT " : "")
            .append(String.join(", ", selectColumns));
        if (table == null) throw new IllegalArgumentException("SELECT requires from(table)");
        sql.append(" FROM ").append(table);
        for (String join : joins) sql.append(join);
        appendWhere(sql);
        if (!groupBy.isEmpty()) sql.append(" GROUP BY ").append(String.join(", ", groupBy));
        if (!havingClauses.isEmpty())
          sql.append(" HAVING ").append(String.join(" ", havingClauses));
        if (!orderBy.isEmpty()) sql.append(" ORDER BY ").append(String.join(", ", orderBy));
        String base = sql.toString();
        if (limit != null || offset != null) {
          base =
              dialect.paginate(
                  base, limit == null ? Long.MAX_VALUE : limit, offset == null ? 0 : offset);
        }
        return new SqlQuery(base, params);
      }
      case INSERT -> {
        if (insertColumns.isEmpty())
          throw new IllegalArgumentException("INSERT requires at least one column");
        sql.append("INSERT INTO ")
            .append(table)
            .append(" (")
            .append(String.join(", ", insertColumns))
            .append(") VALUES (");
        for (int i = 0; i < insertColumns.size(); i++) {
          if (i > 0) sql.append(", ");
          sql.append('?');
        }
        sql.append(')');
        return new SqlQuery(sql.toString(), params);
      }
      case UPDATE -> {
        if (updateSets.isEmpty())
          throw new IllegalArgumentException("UPDATE requires at least one set(column, value)");
        sql.append("UPDATE ").append(table).append(" SET ").append(String.join(", ", updateSets));
        appendWhere(sql);
        return new SqlQuery(sql.toString(), params);
      }
      case DELETE -> {
        sql.append("DELETE FROM ").append(table);
        appendWhere(sql);
        return new SqlQuery(sql.toString(), params);
      }
      default -> throw new IllegalStateException();
    }
  }

  private void appendWhere(StringBuilder sql) {
    if (whereClauses.isEmpty()) return;
    sql.append(" WHERE ").append(String.join(" ", whereClauses));
  }

  private String takeConnector() {
    if (whereClauses.isEmpty() && havingClauses.isEmpty()) return "";
    String c = connector;
    connector = "AND";
    return c;
  }

  private String quoteIdentifier(String identifier) {
    String[] parts = identifier.split("\\.");
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < parts.length; i++) {
      if (i > 0) out.append('.');
      out.append(dialect.quoteIdentifier(parts[i]));
    }
    return out.toString();
  }

  private String quotePath(String identifier) {
    if (identifier.equals("*")) return "*";
    return quoteIdentifier(identifier);
  }

  private void require(Kind expected) {
    if (kind != expected) throw new IllegalStateException("operation not supported for " + kind);
  }

  /** Fluent condition returned by where/andWhere/orWhere/having. */
  public final class Where {
    private final String column;
    private final boolean having;

    private Where(String column, boolean having) {
      this.column = quotePath(column);
      this.having = having;
    }

    public QueryBuilder eq(Object value) {
      return op("=", value);
    }

    public QueryBuilder ne(Object value) {
      return op("<>", value);
    }

    public QueryBuilder gt(Object value) {
      return op(">", value);
    }

    public QueryBuilder gte(Object value) {
      return op(">=", value);
    }

    public QueryBuilder lt(Object value) {
      return op("<", value);
    }

    public QueryBuilder lte(Object value) {
      return op("<=", value);
    }

    public QueryBuilder like(String pattern) {
      return op("LIKE", pattern);
    }

    public QueryBuilder between(Object low, Object high) {
      params.add(low);
      params.add(high);
      add(column + " BETWEEN ? AND ?");
      return QueryBuilder.this;
    }

    public QueryBuilder in(Collection<?> values) {
      Objects.requireNonNull(values, "values");
      if (values.isEmpty()) {
        add("1 = 0");
        return QueryBuilder.this;
      }
      StringBuilder expression = new StringBuilder(column).append(" IN (");
      boolean first = true;
      for (Object value : values) {
        if (!first) expression.append(", ");
        first = false;
        params.add(value);
        expression.append('?');
      }
      expression.append(')');
      add(expression.toString());
      return QueryBuilder.this;
    }

    public QueryBuilder isNull() {
      add(column + " IS NULL");
      return QueryBuilder.this;
    }

    public QueryBuilder isNotNull() {
      add(column + " IS NOT NULL");
      return QueryBuilder.this;
    }

    private QueryBuilder op(String operator, Object value) {
      params.add(value);
      add(column + " " + operator + " ?");
      return QueryBuilder.this;
    }

    private void add(String clause) {
      List<String> target = having ? havingClauses : whereClauses;
      boolean first = target.isEmpty();
      String prefix = first ? "" : (connector + " ");
      connector = "AND";
      target.add(prefix + clause);
    }
  }
}
