package io.nova.data;

/** Maps one query row to a Java object. */
@FunctionalInterface
public interface RowMapper<T> {
  T map(ResultRow row);
}
