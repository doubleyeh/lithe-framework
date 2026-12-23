package io.lithe.data.jdbc;

import io.lithe.data.SqlParameter;
import io.lithe.data.TypeHandler;
import io.lithe.data.TypeHandlerRegistry;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

final class JdbcTypes {

  private JdbcTypes() {}

  static void bindParameter(
      PreparedStatement statement, int index, Object param, TypeHandlerRegistry registry)
      throws SQLException {
    if (param instanceof SqlParameter parameter) {
      TypeHandler<?> handler = parameter.typeHandler();
      if (handler != null) {
        bindWithHandler(statement, index, parameter.value(), handler);
        return;
      }
      Integer jdbcType = parameter.jdbcType();
      if (jdbcType != null) {
        if (parameter.value() == null) statement.setNull(index, jdbcType);
        else statement.setObject(index, parameter.value(), jdbcType);
        return;
      }
      bind(statement, index, parameter.value(), registry);
      return;
    }
    bind(statement, index, param, registry);
  }

  static void bind(
      PreparedStatement statement, int index, Object value, TypeHandlerRegistry registry)
      throws SQLException {
    if (value != null && registry != null) {
      TypeHandler<Object> registered =
          (TypeHandler<Object>) registry.find(value.getClass()).orElse(null);
      if (registered != null) {
        registered.bind(new JdbcParameterBinder(statement, index), value);
        return;
      }
    }
    if (value == null) {
      statement.setObject(index, null);
    } else if (value instanceof UUID uuid) {
      statement.setString(index, uuid.toString());
    } else if (value instanceof Instant instant) {
      statement.setTimestamp(index, Timestamp.from(instant));
    } else if (value instanceof java.time.OffsetDateTime offsetDateTime) {
      statement.setTimestamp(index, Timestamp.from(offsetDateTime.toInstant()));
    } else if (value instanceof Enum<?> enumValue) {
      statement.setString(index, enumValue.name());
    } else {
      statement.setObject(index, value);
    }
  }

  @SuppressWarnings("unchecked")
  private static void bindWithHandler(
      PreparedStatement statement, int index, Object value, TypeHandler<?> handler) {
    ((TypeHandler<Object>) handler).bind(new JdbcParameterBinder(statement, index), value);
  }
}
