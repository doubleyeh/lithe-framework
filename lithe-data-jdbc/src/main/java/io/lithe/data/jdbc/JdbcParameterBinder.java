package io.lithe.data.jdbc;

import io.lithe.data.ParameterBinder;
import java.sql.PreparedStatement;
import java.sql.SQLException;

final class JdbcParameterBinder implements ParameterBinder {

  private final PreparedStatement statement;
  private final int index;

  JdbcParameterBinder(PreparedStatement statement, int index) {
    this.statement = statement;
    this.index = index;
  }

  @Override
  public void bind(Object value) {
    try {
      JdbcTypes.bind(statement, index, value, null);
    } catch (SQLException ex) {
      throw new io.lithe.data.SqlExecutionException(
          "failed to bind parameter", ex, ex.getSQLState(), ex.getErrorCode());
    }
  }

  @Override
  public void bind(Object value, int jdbcType) {
    try {
      if (value == null) statement.setNull(index, jdbcType);
      else statement.setObject(index, value, jdbcType);
    } catch (SQLException ex) {
      throw new io.lithe.data.SqlExecutionException(
          "failed to bind parameter", ex, ex.getSQLState(), ex.getErrorCode());
    }
  }

  @Override
  public void bindNull(int jdbcType) {
    try {
      statement.setNull(index, jdbcType);
    } catch (SQLException ex) {
      throw new io.lithe.data.SqlExecutionException(
          "failed to bind NULL parameter", ex, ex.getSQLState(), ex.getErrorCode());
    }
  }
}
