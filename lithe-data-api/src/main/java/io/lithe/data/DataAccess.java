package io.lithe.data;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Root LITHE Data access facade; owns acquired JDBC resources but never closes user DataSource. */
public interface DataAccess extends AutoCloseable {

  /** Non-transactional SQL operations; each operation acquires and releases its own connection. */
  SqlOperations sql();

  /**
   * Transaction-aware SQL operations: joins the active transaction on the current thread when one
   * exists, otherwise behaves like {@link #sql()}.
   */
  default SqlOperations operations() {
    return sql();
  }

  /**
   * Returns the transaction context active on the current thread/task, if a transaction is active.
   */
  default Optional<TransactionContext> currentTransaction() {
    return Optional.empty();
  }

  DataTransaction transaction();

  default <T> Optional<T> queryOne(String sql, RowMapper<T> mapper, Object... params) {
    return operations().queryOne(sql, mapper, params);
  }

  default <T> List<T> query(String sql, RowMapper<T> mapper, Object... params) {
    return operations().query(sql, mapper, params);
  }

  default <T> List<T> list(String sql, RowMapper<T> mapper, Object... params) {
    return operations().list(sql, mapper, params);
  }

  default <T> Stream<T> stream(String sql, RowMapper<T> mapper, Object... params) {
    return operations().stream(sql, mapper, params);
  }

  default <T> void forEach(String sql, RowMapper<T> mapper, Consumer<T> consumer, Object... params)
      throws Exception {
    operations().forEach(sql, mapper, consumer, params);
  }

  default <T> Optional<T> queryOneNamed(String sql, RowMapper<T> mapper, Map<String, ?> params) {
    return operations().queryOneNamed(sql, mapper, params);
  }

  default <T> List<T> queryNamed(String sql, RowMapper<T> mapper, Map<String, ?> params) {
    return operations().queryNamed(sql, mapper, params);
  }

  default Optional<Object> queryScalar(String sql, Object... params) {
    return operations().queryScalar(sql, params);
  }

  default long queryForLong(String sql, Object... params) {
    return operations().queryForLong(sql, params);
  }

  default int update(String sql, Object... params) {
    return operations().update(sql, params);
  }

  default int updateNamed(String sql, Map<String, ?> params) {
    return operations().updateNamed(sql, params);
  }

  default long insert(String sql, Object... params) {
    return operations().insert(sql, params);
  }

  default long insertNamed(String sql, Map<String, ?> params) {
    return operations().insertNamed(sql, params);
  }

  default GeneratedKeys insertReturningKeys(String sql, Object... params) {
    return operations().insertReturningKeys(sql, params);
  }

  default int[] batchUpdate(String sql, List<Object[]> batchParams) {
    return operations().batchUpdate(sql, batchParams);
  }

  default int[] batchUpdate(String sql, List<Object[]> batchParams, int batchSize) {
    return operations().batchUpdate(sql, batchParams, batchSize);
  }

  default void execute(String sql) {
    operations().execute(sql);
  }

  default SqlOperations withTimeout(Duration timeout) {
    return operations().withTimeout(timeout);
  }

  default SqlOperations withFetchSize(int fetchSize) {
    return operations().withFetchSize(fetchSize);
  }

  @Override
  void close();
}
