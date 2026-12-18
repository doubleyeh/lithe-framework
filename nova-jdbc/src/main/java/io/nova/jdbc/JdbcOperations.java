package io.nova.jdbc;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** JDBC SQL operations contract. */
public interface JdbcOperations {

  int update(String sql, Object... params);

  int updateNamed(String sql, Map<String, ?> params);

  <T> List<T> query(String sql, RowMapper<T> rowMapper, Object... params);

  <T> List<T> queryNamed(String sql, RowMapper<T> rowMapper, Map<String, ?> params);

  <T> Optional<T> queryOne(String sql, RowMapper<T> rowMapper, Object... params);

  <T> Optional<T> queryOneNamed(String sql, RowMapper<T> rowMapper, Map<String, ?> params);

  long queryForLong(String sql, Object... params);

  void execute(String sql);
}
