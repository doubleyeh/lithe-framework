package io.lithe.data.query;

import java.util.List;
import java.util.Objects;

/** Immutable parameterized SQL and ordered parameter values. */
public record SqlQuery(String sql, List<Object> parameters) {
  public SqlQuery {
    Objects.requireNonNull(sql, "sql");
    parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
  }
}
