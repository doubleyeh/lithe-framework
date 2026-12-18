package io.nova.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** JDBC template supporting positional and named SQL parameters and row mapping. */
public final class JdbcTemplate implements JdbcOperations {

  private final ConnectionProvider connectionProvider;

  public JdbcTemplate(ConnectionProvider connectionProvider) {
    this.connectionProvider = Objects.requireNonNull(connectionProvider, "connectionProvider");
  }

  @Override
  public int update(String sql, Object... params) {
    return executeUpdate(sql, params);
  }

  @Override
  public int updateNamed(String sql, Map<String, ?> params) {
    Objects.requireNonNull(params, "params");
    SqlParameterParser.ParsedSql parsed = SqlParameterParser.parse(sql);
    Object[] values = resolveNamed(parsed, params);
    return executeUpdate(parsed.jdbcSql(), values);
  }

  @Override
  public <T> List<T> query(String sql, RowMapper<T> rowMapper, Object... params) {
    Objects.requireNonNull(rowMapper, "rowMapper");
    return executeQuery(sql, rowMapper, params);
  }

  @Override
  public <T> List<T> queryNamed(String sql, RowMapper<T> rowMapper, Map<String, ?> params) {
    Objects.requireNonNull(rowMapper, "rowMapper");
    Objects.requireNonNull(params, "params");
    SqlParameterParser.ParsedSql parsed = SqlParameterParser.parse(sql);
    return executeQuery(parsed.jdbcSql(), rowMapper, resolveNamed(parsed, params));
  }

  @Override
  public <T> Optional<T> queryOne(String sql, RowMapper<T> rowMapper, Object... params) {
    List<T> rows = query(sql, rowMapper, params);
    if (rows.size() > 1) {
      throw new NovaDataException(
          NovaDataException.Reason.MAPPING_FAILED, "query returned more than one row");
    }
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  @Override
  public <T> Optional<T> queryOneNamed(String sql, RowMapper<T> rowMapper, Map<String, ?> params) {
    List<T> rows = queryNamed(sql, rowMapper, params);
    if (rows.size() > 1) {
      throw new NovaDataException(
          NovaDataException.Reason.MAPPING_FAILED, "query returned more than one row");
    }
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  @Override
  public long queryForLong(String sql, Object... params) {
    return query(
            sql,
            resultSet -> {
              Object value = resultSet.getObject(1);
              if (value == null) {
                throw new NovaDataException(
                    NovaDataException.Reason.MAPPING_FAILED, "query result is null");
              }
              return ((Number) value).longValue();
            },
            params)
        .stream()
        .findFirst()
        .orElseThrow(
            () ->
                new NovaDataException(
                    NovaDataException.Reason.MAPPING_FAILED, "query returned no rows"));
  }

  @Override
  public void execute(String sql) {
    withConnection(
        connection -> {
          try (var statement = connection.createStatement()) {
            statement.execute(sql);
            return null;
          } catch (SQLException ex) {
            throw translate(ex, sql);
          }
        },
        sql);
  }

  private int executeUpdate(String sql, Object[] params) {
    return withConnection(
        connection -> {
          try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            return statement.executeUpdate();
          } catch (SQLException ex) {
            throw translate(ex, sql);
          }
        },
        sql);
  }

  private <T> List<T> executeQuery(String sql, RowMapper<T> rowMapper, Object[] params) {
    return withConnection(
        connection -> {
          try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            try (ResultSet resultSet = statement.executeQuery()) {
              List<T> rows = new ArrayList<>();
              while (resultSet.next()) {
                rows.add(rowMapper.mapRow(resultSet));
              }
              return rows;
            }
          } catch (SQLException ex) {
            throw translate(ex, sql);
          }
        },
        sql);
  }

  private <T> T withConnection(ConnectionWork<T> work, String sql) {
    Connection bound = ConnectionBinding.current().orElse(null);
    if (bound != null) {
      return work.run(bound);
    }
    Connection connection = null;
    try {
      connection = connectionProvider.getConnection();
      return work.run(connection);
    } catch (SQLException ex) {
      throw translate(ex, sql);
    } catch (NovaDataException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new NovaDataException(NovaDataException.Reason.SQL_ERROR, "SQL execution failed", ex);
    } finally {
      if (connection != null) {
        try {
          connection.close();
        } catch (SQLException ignored) {
        }
      }
    }
  }

  private static void bind(PreparedStatement statement, Object[] params) throws SQLException {
    if (params == null) {
      return;
    }
    for (int i = 0; i < params.length; i++) {
      statement.setObject(i + 1, params[i]);
    }
  }

  private static Object[] resolveNamed(SqlParameterParser.ParsedSql parsed, Map<String, ?> params) {
    Object[] values = new Object[parsed.parameterNames().size()];
    for (int i = 0; i < values.length; i++) {
      String name = parsed.parameterNames().get(i);
      if (!params.containsKey(name)) {
        throw new NovaDataException(
            NovaDataException.Reason.NAMED_PARAMETER, "missing named SQL parameter: " + name);
      }
      values[i] = params.get(name);
    }
    return values;
  }

  private static NovaDataException translate(SQLException ex, String sql) {
    return new NovaDataException(
        NovaDataException.Reason.SQL_ERROR,
        "SQL execution failed: " + ex.getMessage(),
        ex,
        ex.getSQLState(),
        ex.getErrorCode());
  }

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection);
  }
}
