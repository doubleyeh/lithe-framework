package io.lithe.data;

/** Listener for SQL execution diagnostics (never receives bound parameter values). */
@FunctionalInterface
public interface SqlListener {
  void onSql(SqlEvent event);
}
