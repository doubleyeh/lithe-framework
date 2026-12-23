package io.lithe.data;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** SQL execution contract independent of JDBC types. */
public interface SqlOperations {

  <T> Optional<T> queryOne(String sql, RowMapper<T> mapper, Object... params);

  <T> Optional<T> queryOne(String sql, RowMapper<T> mapper, List<?> params);

  <T> List<T> query(String sql, RowMapper<T> mapper, Object... params);

  <T> List<T> query(String sql, RowMapper<T> mapper, List<?> params);

  <T> List<T> list(String sql, RowMapper<T> mapper, Object... params);

  <T> List<T> list(String sql, RowMapper<T> mapper, List<?> params);

  <T> Optional<T> queryOneNamed(String sql, RowMapper<T> mapper, Map<String, ?> params);

  <T> List<T> queryNamed(String sql, RowMapper<T> mapper, Map<String, ?> params);

  /** Lazy, row-by-row streaming; returned Stream must be closed (try-with-resources). */
  <T> Stream<T> stream(String sql, RowMapper<T> mapper, Object... params);

  /** Streaming row consumer; releases JDBC resources on normal finish or exception. */
  <T> void forEach(String sql, RowMapper<T> mapper, Consumer<T> consumer, Object... params)
      throws Exception;

  Optional<Object> queryScalar(String sql, Object... params);

  long queryForLong(String sql, Object... params);

  int update(String sql, Object... params);

  int update(String sql, List<?> params);

  int updateNamed(String sql, Map<String, ?> params);

  long insert(String sql, Object... params);

  long insertNamed(String sql, Map<String, ?> params);

  GeneratedKeys insertReturningKeys(String sql, Object... params);

  GeneratedKeys insertNamedReturningKeys(String sql, Map<String, ?> params);

  /**
   * Executes an insert batch and returns generated keys in parameter-row order. Implementations
   * should use a single JDBC batch per chunk where the driver supports generated keys for batches.
   */
  default GeneratedKeys batchInsertReturningKeys(
      String sql, List<Object[]> batchParams, int batchSize) {
    java.util.Objects.requireNonNull(sql, "sql");
    java.util.Objects.requireNonNull(batchParams, "batchParams");
    if (batchSize <= 0) {
      throw new DataConfigurationException("batchSize must be greater than zero");
    }
    java.util.List<Map<String, Object>> rows = new java.util.ArrayList<>();
    for (Object[] params : batchParams) {
      GeneratedKeys keys = insertReturningKeys(sql, params);
      rows.addAll(keys.rows());
    }
    return new GeneratedKeys(rows);
  }

  int[] batchUpdate(String sql, List<Object[]> batchParams);

  /** Batch execution split into chunks of at most batchSize statements per JDBC executeBatch. */
  int[] batchUpdate(String sql, List<Object[]> batchParams, int batchSize);

  void execute(String sql);

  SqlOperations withTimeout(Duration timeout);

  SqlOperations withFetchSize(int fetchSize);
}
