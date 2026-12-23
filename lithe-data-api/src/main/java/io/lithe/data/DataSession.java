package io.lithe.data;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Explicit data access session bound to one transaction (or non-transactional scope). */
public interface DataSession {

  SqlOperations sql();

  boolean isActive();

  /** Whether this session was opened as a read-only transaction. */
  default boolean isReadOnly() {
    return false;
  }

  /** Creates a named JDBC savepoint within the active transaction. */
  default void createSavepoint(String name) {
    throw new UnsupportedOperationException("savepoints are not supported by this session");
  }

  /** Rolls back to a previously created named savepoint. */
  default void rollbackToSavepoint(String name) {
    throw new UnsupportedOperationException("savepoints are not supported by this session");
  }

  /** Releases a previously created named savepoint. */
  default void releaseSavepoint(String name) {
    throw new UnsupportedOperationException("savepoints are not supported by this session");
  }

  default <T> Optional<T> queryOne(String sql, RowMapper<T> mapper, Object... params) {
    return sql().queryOne(sql, mapper, params);
  }

  default <T> List<T> query(String sql, RowMapper<T> mapper, Object... params) {
    return sql().query(sql, mapper, params);
  }

  default <T> List<T> list(String sql, RowMapper<T> mapper, Object... params) {
    return sql().list(sql, mapper, params);
  }

  default <T> Stream<T> stream(String sql, RowMapper<T> mapper, Object... params) {
    return sql().stream(sql, mapper, params);
  }

  default <T> void forEach(String sql, RowMapper<T> mapper, Consumer<T> consumer, Object... params)
      throws Exception {
    sql().forEach(sql, mapper, consumer, params);
  }

  default int update(String sql, Object... params) {
    return sql().update(sql, params);
  }

  default long insert(String sql, Object... params) {
    return sql().insert(sql, params);
  }

  default int updateNamed(String sql, Map<String, ?> params) {
    return sql().updateNamed(sql, params);
  }

  default long insertNamed(String sql, Map<String, ?> params) {
    return sql().insertNamed(sql, params);
  }

  default GeneratedKeys insertReturningKeys(String sql, Object... params) {
    return sql().insertReturningKeys(sql, params);
  }

  default int[] batchUpdate(String sql, List<Object[]> batchParams) {
    return sql().batchUpdate(sql, batchParams);
  }

  default int[] batchUpdate(String sql, List<Object[]> batchParams, int batchSize) {
    return sql().batchUpdate(sql, batchParams, batchSize);
  }

  default void execute(String sql) {
    sql().execute(sql);
  }

  default long queryForLong(String sql, Object... params) {
    return sql().queryForLong(sql, params);
  }

  default Optional<Object> queryScalar(String sql, Object... params) {
    return sql().queryScalar(sql, params);
  }

  default <T> Optional<T> queryOneNamed(String sql, RowMapper<T> mapper, Map<String, ?> params) {
    return sql().queryOneNamed(sql, mapper, params);
  }

  default <T> List<T> queryNamed(String sql, RowMapper<T> mapper, Map<String, ?> params) {
    return sql().queryNamed(sql, mapper, params);
  }

  default SqlOperations withTimeout(Duration timeout) {
    return sql().withTimeout(timeout);
  }

  default SqlOperations withFetchSize(int fetchSize) {
    return sql().withFetchSize(fetchSize);
  }
}
