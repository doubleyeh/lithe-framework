package io.lithe.data.jdbc;

import io.lithe.data.DataConfigurationException;
import io.lithe.data.DataDeadlockException;
import io.lithe.data.DataTimeoutException;
import io.lithe.data.GeneratedKeys;
import io.lithe.data.MappingException;
import io.lithe.data.NonUniqueResultException;
import io.lithe.data.RowMapper;
import io.lithe.data.SqlEvent;
import io.lithe.data.SqlExecutionException;
import io.lithe.data.SqlListener;
import io.lithe.data.SqlOperations;
import io.lithe.data.TransactionException;
import io.lithe.data.TypeHandlerRegistry;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Spliterator;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

final class JdbcSqlOperations implements SqlOperations {

  private static final ScheduledExecutorService TIMEOUT_SCHEDULER =
      Executors.newSingleThreadScheduledExecutor(
          new ThreadFactory() {
            private int counter;

            @Override
            public synchronized Thread newThread(Runnable runnable) {
              Thread thread = new Thread(runnable, "lithe-sql-timeout-" + (++counter));
              thread.setDaemon(true);
              return thread;
            }
          });

  private final JdbcConnectionScope scope;
  private final Duration timeout;
  private final int fetchSize;
  private final TypeHandlerRegistry typeHandlers;
  private final SqlListener listener;
  private final boolean readOnly;

  JdbcSqlOperations(
      JdbcConnectionScope scope,
      Duration timeout,
      int fetchSize,
      TypeHandlerRegistry typeHandlers,
      SqlListener listener) {
    this(scope, timeout, fetchSize, typeHandlers, listener, false);
  }

  JdbcSqlOperations(
      JdbcConnectionScope scope,
      Duration timeout,
      int fetchSize,
      TypeHandlerRegistry typeHandlers,
      SqlListener listener,
      boolean readOnly) {
    this.scope = Objects.requireNonNull(scope, "scope");
    this.timeout = timeout;
    this.fetchSize = fetchSize;
    this.typeHandlers = typeHandlers;
    this.listener = listener;
    this.readOnly = readOnly;
  }

  @Override
  public <T> Optional<T> queryOne(String sql, RowMapper<T> mapper, Object... params) {
    return one(query(sql, mapper, params));
  }

  @Override
  public <T> Optional<T> queryOne(String sql, RowMapper<T> mapper, List<?> params) {
    return one(query(sql, mapper, params));
  }

  private static <T> Optional<T> one(List<T> rows) {
    if (rows.size() > 1) {
      throw new NonUniqueResultException(
          "query returned " + rows.size() + " rows, expected at most one");
    }
    return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.get(0));
  }

  @Override
  public <T> List<T> query(String sql, RowMapper<T> mapper, Object... params) {
    Objects.requireNonNull(sql, "sql");
    Objects.requireNonNull(mapper, "mapper");
    return queryInternal(sql, mapper, normalize(params));
  }

  @Override
  public <T> List<T> query(String sql, RowMapper<T> mapper, List<?> params) {
    Objects.requireNonNull(sql, "sql");
    Objects.requireNonNull(mapper, "mapper");
    Objects.requireNonNull(params, "params");
    return queryInternal(sql, mapper, params.toArray());
  }

  @Override
  public <T> List<T> list(String sql, RowMapper<T> mapper, Object... params) {
    return query(sql, mapper, params);
  }

  @Override
  public <T> List<T> list(String sql, RowMapper<T> mapper, List<?> params) {
    return query(sql, mapper, params);
  }

  private <T> List<T> queryInternal(String sql, RowMapper<T> mapper, Object[] params) {
    return withConnection(
        sql,
        params,
        0,
        connection -> {
          try (PreparedStatement statement = connection.prepareStatement(sql);
              TimeoutGuard timeoutGuard = armTimeout(statement)) {
            bindAll(statement, params);
            try (ResultSet resultSet = statement.executeQuery()) {
              ColumnResolver columns = ColumnResolver.of(resultSet.getMetaData());
              List<T> rows = new ArrayList<>();
              while (resultSet.next()) {
                rows.add(mapper.map(new JdbcResultRow(resultSet, columns, typeHandlers)));
              }
              return Collections.unmodifiableList(rows);
            }
          }
        });
  }

  @Override
  public <T> Optional<T> queryOneNamed(String sql, RowMapper<T> mapper, Map<String, ?> params) {
    return one(queryNamed(sql, mapper, params));
  }

  @Override
  public <T> List<T> queryNamed(String sql, RowMapper<T> mapper, Map<String, ?> params) {
    Objects.requireNonNull(sql, "sql");
    Objects.requireNonNull(mapper, "mapper");
    NamedSqlParser.ParsedSql parsed = NamedSqlParser.parse(sql);
    return queryInternal(parsed.sql(), mapper, resolveNamed(parsed, params));
  }

  @Override
  public <T> Stream<T> stream(String sql, RowMapper<T> mapper, Object... params) {
    Objects.requireNonNull(sql, "sql");
    Objects.requireNonNull(mapper, "mapper");
    RowCursor<T> cursor = new RowCursor<>(sql, mapper, normalize(params));
    Spliterator<T> spliterator =
        new Spliterator<>() {
          @Override
          public boolean tryAdvance(Consumer<? super T> action) {
            Objects.requireNonNull(action, "action");
            try {
              if (!cursor.advance()) {
                return false;
              }
              action.accept(cursor.current());
              return true;
            } catch (RuntimeException | Error ex) {
              cursor.closeQuietly();
              throw ex;
            }
          }

          @Override
          public Spliterator<T> trySplit() {
            return null;
          }

          @Override
          public long estimateSize() {
            return Long.MAX_VALUE;
          }

          @Override
          public int characteristics() {
            return Spliterator.ORDERED | Spliterator.NONNULL;
          }
        };
    return StreamSupport.stream(spliterator, false).onClose(cursor::close);
  }

  @Override
  public <T> void forEach(String sql, RowMapper<T> mapper, Consumer<T> consumer, Object... params)
      throws Exception {
    Objects.requireNonNull(sql, "sql");
    Objects.requireNonNull(mapper, "mapper");
    Objects.requireNonNull(consumer, "consumer");
    RowCursor<T> cursor = new RowCursor<>(sql, mapper, normalize(params));
    Throwable primary = null;
    try {
      while (cursor.advance()) {
        consumer.accept(cursor.current());
      }
    } catch (RuntimeException | Error ex) {
      primary = ex;
      throw ex;
    } catch (Exception ex) {
      primary = ex;
      throw ex;
    } finally {
      try {
        cursor.close();
      } catch (RuntimeException closeEx) {
        if (primary != null) primary.addSuppressed(closeEx);
        else throw closeEx;
      }
    }
  }

  @Override
  public Optional<Object> queryScalar(String sql, Object... params) {
    Scalar scalar = scalarInternal(sql, normalize(params));
    return scalar.hasRow() && scalar.value() != null
        ? Optional.of(scalar.value())
        : Optional.empty();
  }

  @Override
  public long queryForLong(String sql, Object... params) {
    Scalar scalar = scalarInternal(sql, normalize(params));
    if (!scalar.hasRow() || scalar.value() == null) {
      throw new SqlExecutionException("scalar query returned no numeric value");
    }
    Object value = scalar.value();
    try {
      if (value instanceof Long
          || value instanceof Integer
          || value instanceof Short
          || value instanceof Byte) {
        return ((Number) value).longValue();
      }
      if (value instanceof BigDecimal decimal) return decimal.longValueExact();
      if (value instanceof BigInteger integer) return integer.longValueExact();
      if (value instanceof Number number) return new BigDecimal(number.toString()).longValueExact();
      if (value instanceof String string) return new BigDecimal(string).longValueExact();
    } catch (ArithmeticException | NumberFormatException ex) {
      throw new MappingException(
          "scalar value cannot be represented as long without loss: " + value, ex);
    }
    throw new MappingException("scalar value is not numeric: " + value);
  }

  private Scalar scalarInternal(String sql, Object[] params) {
    Objects.requireNonNull(sql, "sql");
    return withConnection(
        sql,
        params,
        0,
        connection -> {
          try (PreparedStatement statement = connection.prepareStatement(sql);
              TimeoutGuard timeoutGuard = armTimeout(statement)) {
            bindAll(statement, params);
            try (ResultSet resultSet = statement.executeQuery()) {
              if (!resultSet.next()) return new Scalar(false, null);
              Object value = resultSet.getObject(1);
              if (resultSet.wasNull()) value = null;
              if (resultSet.next()) {
                throw new NonUniqueResultException("scalar query returned more than one row");
              }
              return new Scalar(true, value);
            }
          }
        });
  }

  @Override
  public int update(String sql, Object... params) {
    Objects.requireNonNull(sql, "sql");
    return updateInternal(sql, normalize(params));
  }

  @Override
  public int update(String sql, List<?> params) {
    Objects.requireNonNull(sql, "sql");
    Objects.requireNonNull(params, "params");
    return updateInternal(sql, params.toArray());
  }

  private int updateInternal(String sql, Object[] params) {
    ensureWritable();
    return withConnection(
        sql,
        params,
        0,
        connection -> {
          try (PreparedStatement statement = connection.prepareStatement(sql);
              TimeoutGuard timeoutGuard = armTimeout(statement)) {
            bindAll(statement, params);
            return statement.executeUpdate();
          }
        });
  }

  @Override
  public int updateNamed(String sql, Map<String, ?> params) {
    Objects.requireNonNull(sql, "sql");
    NamedSqlParser.ParsedSql parsed = NamedSqlParser.parse(sql);
    return updateInternal(parsed.sql(), resolveNamed(parsed, params));
  }

  @Override
  public long insert(String sql, Object... params) {
    return insertReturningKeys(sql, params).singleKey();
  }

  @Override
  public long insertNamed(String sql, Map<String, ?> params) {
    return insertNamedReturningKeys(sql, params).singleKey();
  }

  @Override
  public GeneratedKeys insertReturningKeys(String sql, Object... params) {
    Objects.requireNonNull(sql, "sql");
    return insertInternal(sql, normalize(params));
  }

  @Override
  public GeneratedKeys insertNamedReturningKeys(String sql, Map<String, ?> params) {
    Objects.requireNonNull(sql, "sql");
    NamedSqlParser.ParsedSql parsed = NamedSqlParser.parse(sql);
    return insertInternal(parsed.sql(), resolveNamed(parsed, params));
  }

  private GeneratedKeys insertInternal(String sql, Object[] params) {
    ensureWritable();
    return withConnection(
        sql,
        params,
        0,
        connection -> {
          try (PreparedStatement statement =
                  connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
              TimeoutGuard timeoutGuard = armTimeout(statement)) {
            bindAll(statement, params);
            statement.executeUpdate();
            List<Map<String, Object>> rows = new ArrayList<>();
            readGeneratedKeys(statement, rows);
            return new GeneratedKeys(rows);
          }
        });
  }

  private static void readGeneratedKeys(PreparedStatement statement, List<Map<String, Object>> rows)
      throws SQLException {
    try (ResultSet keys = statement.getGeneratedKeys()) {
      if (keys == null) return;
      ResultSetMetaData metadata = keys.getMetaData();
      int columns = metadata.getColumnCount();
      while (keys.next()) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 1; i <= columns; i++) {
          String label = metadata.getColumnLabel(i);
          if (label == null || label.isBlank()) label = "GENERATED_KEY" + i;
          Object value = keys.getObject(i);
          if (keys.wasNull()) value = null;
          row.put(label, value);
        }
        rows.add(Collections.unmodifiableMap(row));
      }
    }
  }

  @Override
  public GeneratedKeys batchInsertReturningKeys(
      String sql, List<Object[]> batchParams, int batchSize) {
    Objects.requireNonNull(sql, "sql");
    Objects.requireNonNull(batchParams, "batchParams");
    if (batchSize <= 0) {
      throw new DataConfigurationException("batchSize must be greater than zero");
    }
    ensureWritable();
    if (batchParams.isEmpty()) return new GeneratedKeys(List.of());
    return withConnection(
        sql,
        firstBatchChunkParameters(batchParams, batchSize),
        Math.min(batchSize, batchParams.size()),
        connection -> {
          List<Map<String, Object>> rows = new ArrayList<>();
          for (int start = 0; start < batchParams.size(); start += batchSize) {
            int end = Math.min(batchParams.size(), start + batchSize);
            try (PreparedStatement statement =
                    connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
                TimeoutGuard timeoutGuard = armTimeout(statement)) {
              for (int row = start; row < end; row++) {
                Object[] params = batchParams.get(row);
                if (params != null) {
                  for (int i = 0; i < params.length; i++) {
                    JdbcTypes.bindParameter(statement, i + 1, params[i], typeHandlers);
                  }
                }
                statement.addBatch();
              }
              statement.executeBatch();
              readGeneratedKeys(statement, rows);
            }
          }
          return new GeneratedKeys(rows);
        });
  }

  @Override
  public int[] batchUpdate(String sql, List<Object[]> batchParams) {
    Objects.requireNonNull(sql, "sql");
    Objects.requireNonNull(batchParams, "batchParams");
    return batchUpdate(sql, batchParams, Math.max(1, batchParams.size()));
  }

  @Override
  public int[] batchUpdate(String sql, List<Object[]> batchParams, int batchSize) {
    Objects.requireNonNull(sql, "sql");
    Objects.requireNonNull(batchParams, "batchParams");
    if (batchSize <= 0) {
      throw new DataConfigurationException("batchSize must be greater than zero");
    }
    ensureWritable();
    return withConnection(
        sql,
        firstBatchChunkParameters(batchParams, batchSize),
        Math.min(batchSize, Math.max(1, batchParams.size())),
        connection -> {
          List<Integer> results = new ArrayList<>();
          for (int start = 0; start < batchParams.size(); start += batchSize) {
            int end = Math.min(batchParams.size(), start + batchSize);
            try (PreparedStatement statement = connection.prepareStatement(sql);
                TimeoutGuard timeoutGuard = armTimeout(statement)) {
              for (int row = start; row < end; row++) {
                Object[] params = batchParams.get(row);
                int length = params == null ? 0 : params.length;
                for (int i = 0; i < length; i++) {
                  JdbcTypes.bindParameter(statement, i + 1, params[i], typeHandlers);
                }
                statement.addBatch();
              }
              for (int count : statement.executeBatch()) results.add(count);
            }
          }
          int[] counts = new int[results.size()];
          for (int i = 0; i < counts.length; i++) counts[i] = results.get(i);
          return counts;
        });
  }

  @Override
  public void execute(String sql) {
    Objects.requireNonNull(sql, "sql");
    ensureWritable();
    withConnection(
        sql,
        null,
        0,
        connection -> {
          try (Statement statement = connection.createStatement();
              TimeoutGuard timeoutGuard = armTimeout(statement)) {
            statement.execute(sql);
            return null;
          }
        });
  }

  @Override
  public SqlOperations withTimeout(Duration timeout) {
    Objects.requireNonNull(timeout, "timeout");
    if (timeout.isZero() || timeout.isNegative()) {
      throw new DataConfigurationException("query timeout must be greater than zero");
    }
    return new JdbcSqlOperations(scope, timeout, fetchSize, typeHandlers, listener);
  }

  @Override
  public SqlOperations withFetchSize(int fetchSize) {
    if (fetchSize <= 0) {
      throw new DataConfigurationException("fetchSize must be greater than zero");
    }
    return new JdbcSqlOperations(scope, timeout, fetchSize, typeHandlers, listener);
  }

  private void applyTimeout(Statement statement) throws SQLException {
    if (timeout == null) return;
    long millis = timeout.toMillis();
    long seconds = Math.max(1L, (millis + 999L) / 1000L);
    int queryTimeout = seconds > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) seconds;
    statement.setQueryTimeout(queryTimeout);
  }

  private TimeoutGuard armTimeout(Statement statement) throws SQLException {
    applyTimeout(statement);
    if (timeout == null) return new TimeoutGuard(null, 0L);
    long millis = Math.max(1L, timeout.toMillis());
    java.util.concurrent.atomic.AtomicBoolean cancelled =
        new java.util.concurrent.atomic.AtomicBoolean();
    ScheduledFuture<?> future =
        TIMEOUT_SCHEDULER.schedule(
            () -> {
              cancelled.set(true);
              try {
                statement.cancel();
              } catch (SQLException ignored) {
                // Statement may already be closed; database-side timeout is also configured.
              }
            },
            millis,
            TimeUnit.MILLISECONDS);
    return new TimeoutGuard(future, millis, cancelled);
  }

  private void ensureWritable() {
    if (readOnly) {
      throw new TransactionException("SQL write is not allowed in a read-only transaction");
    }
  }

  private void bindAll(PreparedStatement statement, Object[] params) throws SQLException {
    for (int i = 0; i < params.length; i++) {
      JdbcTypes.bindParameter(statement, i + 1, params[i], typeHandlers);
    }
  }

  private static Object[] normalize(Object[] params) {
    return params == null ? new Object[0] : params;
  }

  private static Object[] resolveNamed(NamedSqlParser.ParsedSql parsed, Map<String, ?> params) {
    if (params == null) {
      if (parsed.names().isEmpty()) return new Object[0];
      throw new SqlExecutionException("named parameters map must not be null");
    }
    Object[] values = new Object[parsed.names().size()];
    for (int i = 0; i < values.length; i++) {
      String name = parsed.names().get(i);
      if (!params.containsKey(name)) {
        throw new SqlExecutionException("missing named SQL parameter: " + name);
      }
      values[i] = params.get(name);
    }
    return values;
  }

  private <T> T withConnection(String sql, Object[] params, int batchSize, ConnectionWork<T> work) {
    Connection connection = null;
    Throwable primary = null;
    long startNanos = System.nanoTime();
    boolean success = false;
    try {
      connection = scope.acquire();
      T result = work.run(connection);
      success = true;
      return result;
    } catch (SQLException ex) {
      SqlExecutionException translated = translate(ex);
      primary = translated;
      throw translated;
    } catch (RuntimeException | Error ex) {
      primary = ex;
      throw ex;
    } finally {
      if (listener != null) {
        listener.onSql(
            new SqlEvent(
                sql,
                Duration.ofNanos(Math.max(0L, System.nanoTime() - startNanos)),
                success,
                eventParameters(params),
                batchSize));
      }
      if (connection != null) {
        try {
          scope.release(connection);
        } catch (SQLException closeEx) {
          SqlExecutionException translated = translate(closeEx);
          if (primary != null) primary.addSuppressed(translated);
          else throw translated;
        } catch (RuntimeException closeEx) {
          if (primary != null) primary.addSuppressed(closeEx);
          else throw closeEx;
        }
      }
    }
  }

  private static Object[] firstBatchChunkParameters(List<Object[]> batchParams, int batchSize) {
    if (batchParams.isEmpty()) return null;
    List<Object> values = new ArrayList<>();
    int limit = Math.min(Math.max(1, batchSize), batchParams.size());
    for (int row = 0; row < limit; row++) {
      Object[] params = batchParams.get(row);
      if (params != null) Collections.addAll(values, params);
    }
    return values.toArray();
  }

  private static List<Object> eventParameters(Object[] params) {
    if (params == null || params.length == 0) return List.of();
    List<Object> values = new ArrayList<>(params.length);
    Collections.addAll(values, params);
    return values;
  }

  private SqlExecutionException translate(SQLException ex) {
    String state = ex.getSQLState();
    if ("40001".equals(state) || ex.getErrorCode() == 1213) {
      return new DataDeadlockException(
          "SQL deadlock detected: " + ex.getMessage(), ex, ex.getSQLState(), ex.getErrorCode());
    }
    boolean mysqlInterrupted =
        timeout != null && ("70100".equals(state) || ex.getErrorCode() == 1317);
    String message = ex.getMessage() == null ? "" : ex.getMessage().toLowerCase();
    boolean clientCancelled =
        timeout != null
            && (ex.getClass().getSimpleName().toLowerCase().contains("cancel")
                || message.contains("cancelled")
                || message.contains("canceled"));
    if (ex instanceof java.sql.SQLTimeoutException
        || "HY008".equals(state)
        || mysqlInterrupted
        || clientCancelled) {
      return new DataTimeoutException(
          "SQL execution timed out: " + ex.getMessage(), ex, ex.getSQLState(), ex.getErrorCode());
    }
    return new SqlExecutionException(
        "SQL execution failed: " + ex.getMessage(), ex, ex.getSQLState(), ex.getErrorCode());
  }

  private static final class TimeoutGuard implements AutoCloseable {
    private final ScheduledFuture<?> future;
    private final long timeoutMillis;
    private final java.util.concurrent.atomic.AtomicBoolean cancelled;

    private TimeoutGuard(ScheduledFuture<?> future, long timeoutMillis) {
      this(future, timeoutMillis, new java.util.concurrent.atomic.AtomicBoolean());
    }

    private TimeoutGuard(
        ScheduledFuture<?> future,
        long timeoutMillis,
        java.util.concurrent.atomic.AtomicBoolean cancelled) {
      this.future = future;
      this.timeoutMillis = timeoutMillis;
      this.cancelled = cancelled;
    }

    @Override
    public void close() {
      if (future != null) future.cancel(false);
      if (cancelled.get()) {
        throw new DataTimeoutException(
            "SQL execution timed out after " + timeoutMillis + " ms", null, null, 0);
      }
    }
  }

  private record Scalar(boolean hasRow, Object value) {}

  private enum CursorState {
    NEW,
    OPEN,
    EXHAUSTED,
    CLOSED
  }

  private final class RowCursor<T> {
    private final String sql;
    private final RowMapper<T> mapper;
    private final Object[] params;
    private Connection connection;
    private PreparedStatement statement;
    private TimeoutGuard timeoutGuard;
    private ResultSet resultSet;
    private ColumnResolver columns;
    private T current;
    private CursorState state = CursorState.NEW;

    private RowCursor(String sql, RowMapper<T> mapper, Object[] params) {
      this.sql = sql;
      this.mapper = mapper;
      this.params = params;
    }

    T current() {
      return current;
    }

    boolean advance() {
      if (state == CursorState.CLOSED) {
        throw new IllegalStateException("stream is already closed");
      }
      if (state == CursorState.EXHAUSTED) {
        return false;
      }
      try {
        if (state == CursorState.NEW) {
          open();
          state = CursorState.OPEN;
        }
        if (!resultSet.next()) {
          state = CursorState.EXHAUSTED;
          closeQuietly();
          return false;
        }
        current = mapper.map(new JdbcResultRow(resultSet, columns, typeHandlers));
        return true;
      } catch (SQLException ex) {
        closeQuietly();
        throw translate(ex);
      } catch (RuntimeException | Error ex) {
        closeQuietly();
        throw ex;
      }
    }

    private void open() throws SQLException {
      long startNanos = System.nanoTime();
      connection = scope.acquire();
      try {
        statement =
            connection.prepareStatement(
                sql, ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
        timeoutGuard = armTimeout(statement);
        if (fetchSize > 0) {
          statement.setFetchSize(fetchSize);
        }
        bindAll(statement, params);
        resultSet = statement.executeQuery();
        columns = ColumnResolver.of(resultSet.getMetaData());
        if (listener != null) {
          listener.onSql(
              new SqlEvent(
                  sql,
                  Duration.ofNanos(Math.max(0L, System.nanoTime() - startNanos)),
                  true,
                  eventParameters(params),
                  0));
        }
      } catch (SQLException | RuntimeException ex) {
        if (listener != null) {
          listener.onSql(
              new SqlEvent(
                  sql,
                  Duration.ofNanos(Math.max(0L, System.nanoTime() - startNanos)),
                  false,
                  eventParameters(params),
                  0));
        }
        closeResourcesQuietly();
        throw ex;
      }
    }

    private void closeQuietly() {
      try {
        closeResourcesThrowable();
      } catch (SQLException | RuntimeException ignored) {
      }
      state = CursorState.CLOSED;
    }

    void close() {
      if (state == CursorState.CLOSED) return;
      try {
        closeResourcesThrowable();
      } catch (SQLException ex) {
        throw translate(ex);
      } catch (RuntimeException ex) {
        throw ex;
      } finally {
        state = CursorState.CLOSED;
      }
    }

    private void closeResourcesThrowable() throws SQLException {
      SQLException failure = null;
      RuntimeException timeoutFailure = null;
      TimeoutGuard guard = timeoutGuard;
      timeoutGuard = null;
      if (guard != null) {
        try {
          guard.close();
        } catch (RuntimeException ex) {
          timeoutFailure = ex;
        }
      }
      try {
        if (resultSet != null) resultSet.close();
      } catch (SQLException ex) {
        failure = ex;
      } finally {
        try {
          if (statement != null) statement.close();
        } catch (SQLException ex) {
          if (failure != null) failure.addSuppressed(ex);
          else failure = ex;
        } finally {
          Connection resource = connection;
          connection = null;
          if (resource != null) {
            try {
              scope.release(resource);
            } catch (SQLException ex) {
              if (failure != null) failure.addSuppressed(ex);
              else failure = ex;
            }
          }
          resultSet = null;
          statement = null;
        }
      }
      if (timeoutFailure != null) {
        if (failure != null) timeoutFailure.addSuppressed(failure);
        throw timeoutFailure;
      }
      if (failure != null) throw failure;
    }

    private void closeResourcesQuietly() {
      try {
        closeResourcesThrowable();
      } catch (SQLException | RuntimeException ignored) {
      }
    }
  }

  @FunctionalInterface
  private interface ConnectionWork<T> {
    T run(Connection connection) throws SQLException;
  }
}

interface JdbcConnectionScope {
  Connection acquire() throws SQLException;

  void release(Connection connection) throws SQLException;
}
