package io.lithe.data.jdbc;

import io.lithe.data.DataAccess;
import io.lithe.data.DataConfigurationException;
import io.lithe.data.DataSession;
import io.lithe.data.DataTransaction;
import io.lithe.data.SqlExecutionException;
import io.lithe.data.SqlListener;
import io.lithe.data.SqlOperations;
import io.lithe.data.TransactionCallback;
import io.lithe.data.TransactionContext;
import io.lithe.data.TransactionDefinition;
import io.lithe.data.TransactionException;
import io.lithe.data.TransactionIsolation;
import io.lithe.data.TransactionPropagation;
import io.lithe.data.TransactionSynchronization;
import io.lithe.data.TypeHandlerRegistry;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;

/** JDBC implementation of {@link DataAccess} backed by a user-supplied standard DataSource. */
public final class JdbcDataAccess implements DataAccess {

  private final DataSource dataSource;
  private final int fetchSize;
  private final TypeHandlerRegistry typeHandlers;
  private final SqlListener sqlListener;
  private final AtomicBoolean closed = new AtomicBoolean();
  private final ThreadLocal<TxContext> active = new ThreadLocal<>();
  private final JdbcConnectionScope nonTransactionalScope;

  private JdbcDataAccess(Builder builder) {
    this.dataSource = builder.dataSource;
    this.fetchSize = builder.fetchSize;
    this.typeHandlers = builder.typeHandlers;
    this.sqlListener = builder.sqlListener;
    this.nonTransactionalScope =
        new JdbcConnectionScope() {
          @Override
          public Connection acquire() throws SQLException {
            ensureOpen();
            return dataSource.getConnection();
          }

          @Override
          public void release(Connection connection) throws SQLException {
            connection.close();
          }
        };
  }

  public static JdbcDataAccess create(DataSource dataSource) {
    return builder(dataSource).build();
  }

  public static JdbcDataAccess create(DataSource dataSource, int fetchSize) {
    return builder(dataSource).fetchSize(fetchSize).build();
  }

  public static Builder builder(DataSource dataSource) {
    if (dataSource == null) {
      throw new DataConfigurationException("DataSource must not be null");
    }
    return new Builder(dataSource);
  }

  @Override
  public SqlOperations sql() {
    ensureOpen();
    return new JdbcSqlOperations(nonTransactionalScope, null, fetchSize, typeHandlers, sqlListener);
  }

  @Override
  public SqlOperations operations() {
    ensureOpen();
    TxContext context = active.get();
    if (context != null && context.active) {
      return transactionalOperations(context);
    }
    return sql();
  }

  @Override
  public Optional<TransactionContext> currentTransaction() {
    TxContext context = active.get();
    if (context != null && context.active) {
      return Optional.of(context);
    }
    return Optional.empty();
  }

  @Override
  public DataTransaction transaction() {
    ensureOpen();
    return new DataTransaction() {
      @Override
      public <T> T execute(TransactionDefinition definition, TransactionCallback<T> callback) {
        return JdbcDataAccess.this.executeTransaction(definition, callback);
      }
    };
  }

  private <T> T executeTransaction(
      TransactionDefinition definition, TransactionCallback<T> callback) {
    ensureOpen();
    Objects.requireNonNull(definition, "definition");
    Objects.requireNonNull(callback, "callback");
    TxContext existing = active.get();
    TransactionPropagation propagation = definition.propagation();
    switch (propagation) {
      case REQUIRED:
        return existing != null ? participate(existing, callback) : startNew(definition, callback);
      case REQUIRES_NEW:
        {
          if (existing == null) return startNew(definition, callback);
          active.remove();
          try {
            return startNew(definition, callback);
          } finally {
            active.set(existing);
          }
        }
      case NESTED:
        return existing == null
            ? startNew(definition, callback)
            : executeNested(existing, callback);
      case SUPPORTS:
        return existing != null
            ? participate(existing, callback)
            : withoutTransaction(definition, callback);
      case MANDATORY:
        if (existing == null) {
          throw new TransactionException("mandatory transaction requires an active transaction");
        }
        return participate(existing, callback);
      case NEVER:
        if (existing != null) {
          throw new TransactionException("NEVER propagation forbids an active transaction");
        }
        return withoutTransaction(definition, callback);
      default:
        throw new TransactionException("unsupported transaction propagation: " + propagation);
    }
  }

  private <T> T withoutTransaction(
      TransactionDefinition definition, TransactionCallback<T> callback) {
    AtomicBoolean sessionActive = new AtomicBoolean(true);
    DataSession session =
        new DataSession() {
          @Override
          public SqlOperations sql() {
            if (!sessionActive.get()) {
              throw new TransactionException("data session is no longer active");
            }
            return new JdbcSqlOperations(
                nonTransactionalScope,
                definition.timeout(),
                fetchSize,
                typeHandlers,
                sqlListener,
                definition.readOnly());
          }

          @Override
          public boolean isActive() {
            return sessionActive.get();
          }

          @Override
          public boolean isReadOnly() {
            return definition.readOnly();
          }
        };
    try {
      return callback.execute(session);
    } catch (RuntimeException | Error ex) {
      throw ex;
    } catch (Exception ex) {
      throw new TransactionException("transaction callback failed", ex);
    } finally {
      sessionActive.set(false);
    }
  }

  private <T> T startNew(TransactionDefinition definition, TransactionCallback<T> callback) {
    Connection connection;
    try {
      connection = dataSource.getConnection();
    } catch (SQLException ex) {
      throw new TransactionException(
          "failed to acquire connection for transaction", ex, ex.getSQLState(), ex.getErrorCode());
    }
    TransactionState original = new TransactionState();
    try {
      original.autoCommit = connection.getAutoCommit();
      original.isolation = connection.getTransactionIsolation();
      original.readOnly = connection.isReadOnly();
      int targetIsolation = mapIsolation(definition.isolation());
      if (targetIsolation != 0 && targetIsolation != original.isolation) {
        connection.setTransactionIsolation(targetIsolation);
        original.isolationChanged = true;
      }
      if (definition.readOnly() != original.readOnly) {
        connection.setReadOnly(definition.readOnly());
        original.readOnlyChanged = true;
      }
      if (original.autoCommit) {
        connection.setAutoCommit(false);
        original.autoCommitChanged = true;
      }
    } catch (SQLException ex) {
      restoreQuietly(connection, original);
      closeQuietly(connection);
      throw new TransactionException(
          "failed to begin transaction", ex, ex.getSQLState(), ex.getErrorCode());
    }
    TxContext context =
        new TxContext(
            connection,
            original,
            definition.timeout(),
            fetchSize,
            typeHandlers,
            definition.readOnly());
    active.set(context);
    JdbcDataSession session = new JdbcDataSession(this, context);
    boolean settled = false;
    boolean committed = false;
    Throwable failure = null;
    try {
      T result = callback.execute(session);
      if (context.depth != 1) {
        throw new TransactionException("nested transaction scopes are still active");
      }
      if (context.rollbackOnly) {
        TransactionException rollbackOnly =
            new TransactionException("transaction is marked rollback-only");
        rollbackWithSuppression(context, rollbackOnly);
        settled = true;
        failure = rollbackOnly;
        throw rollbackOnly;
      }
      invokeBeforeCommit(context);
      try {
        connection.commit();
        settled = true;
        committed = true;
      } catch (SQLException commitEx) {
        TransactionException wrapped =
            new TransactionException(
                "transaction commit failed",
                commitEx,
                commitEx.getSQLState(),
                commitEx.getErrorCode());
        rollbackWithSuppression(context, wrapped);
        settled = true;
        failure = wrapped;
        throw wrapped;
      }
      return result;
    } catch (RuntimeException | Error ex) {
      if (!settled) {
        rollbackWithSuppression(context, ex);
        settled = true;
      }
      failure = ex;
      throw ex;
    } catch (Exception ex) {
      if (!settled) {
        rollbackWithSuppression(context, ex);
        settled = true;
      }
      TransactionException wrapped = new TransactionException("transaction failed", ex);
      failure = wrapped;
      throw wrapped;
    } finally {
      context.active = false;
      if (active.get() == context) active.remove();
      Throwable completionFailure = null;
      try {
        invokeAfterCompletion(context, committed);
      } catch (RuntimeException | Error ex) {
        completionFailure = ex;
        if (failure != null) {
          failure.addSuppressed(ex);
        }
      }
      restoreTransactionState(connection, original, failure != null ? failure : completionFailure);
      try {
        connection.close();
      } catch (SQLException closeEx) {
        if (failure != null) {
          failure.addSuppressed(closeEx);
        } else if (completionFailure != null) {
          completionFailure.addSuppressed(closeEx);
        } else {
          throw new TransactionException(
              "failed to close transaction connection",
              closeEx,
              closeEx.getSQLState(),
              closeEx.getErrorCode());
        }
      }
      if (completionFailure != null && failure == null) {
        if (completionFailure instanceof Error error) {
          throw error;
        }
        throw (RuntimeException) completionFailure;
      }
    }
  }

  private static void invokeBeforeCommit(TxContext context) {
    for (TransactionSynchronization synchronization : context.synchronizationsSnapshot()) {
      synchronization.beforeCommit(context.readOnly);
    }
  }

  private static void invokeAfterCompletion(TxContext context, boolean committed) {
    Throwable firstFailure = null;
    for (TransactionSynchronization synchronization : context.synchronizationsSnapshot()) {
      try {
        synchronization.afterCompletion(committed);
      } catch (RuntimeException | Error ex) {
        if (firstFailure == null) {
          firstFailure = ex;
        } else {
          firstFailure.addSuppressed(ex);
        }
      }
    }
    if (firstFailure instanceof Error error) {
      throw error;
    }
    if (firstFailure != null) {
      throw (RuntimeException) firstFailure;
    }
  }

  private void restoreTransactionState(
      Connection connection, TransactionState original, Throwable primary) {
    if (original.autoCommitChanged) {
      try {
        connection.setAutoCommit(original.autoCommit);
      } catch (SQLException ex) {
        if (primary != null) primary.addSuppressed(ex);
      }
    }
    if (original.isolationChanged) {
      try {
        connection.setTransactionIsolation(original.isolation);
      } catch (SQLException ex) {
        if (primary != null) primary.addSuppressed(ex);
      }
    }
    if (original.readOnlyChanged) {
      try {
        connection.setReadOnly(original.readOnly);
      } catch (SQLException ex) {
        if (primary != null) primary.addSuppressed(ex);
      }
    }
  }

  private void restoreQuietly(Connection connection, TransactionState original) {
    restoreTransactionState(connection, original, null);
  }

  private <T> T executeNested(TxContext context, TransactionCallback<T> callback) {
    if (!context.active) {
      throw new TransactionException("transaction is not active");
    }
    String name = "lithe_nested_" + (++context.nestedCounter);
    Savepoint savepoint;
    try {
      savepoint = context.connection.setSavepoint(name);
    } catch (SQLException ex) {
      throw new TransactionException(
          "failed to create savepoint", ex, ex.getSQLState(), ex.getErrorCode());
    }
    boolean previousRollbackOnly = context.rollbackOnly;
    context.depth++;
    Map<TransactionSynchronization, Object> tokens = context.captureSavepoint(name);
    Throwable primary = null;
    try {
      T result = callback.execute(new JdbcDataSession(this, context));
      try {
        context.connection.releaseSavepoint(savepoint);
      } catch (SQLException ex) {
        throw new TransactionException(
            "failed to release savepoint", ex, ex.getSQLState(), ex.getErrorCode());
      }
      context.releaseSavepoint(name, tokens);
      return result;
    } catch (RuntimeException | Error ex) {
      primary = ex;
      rollbackToSavepointQuietly(context.connection, savepoint, primary);
      context.rollbackSavepoint(name, tokens);
      context.rollbackOnly = previousRollbackOnly;
      throw ex;
    } catch (Exception ex) {
      primary = ex;
      rollbackToSavepointQuietly(context.connection, savepoint, primary);
      context.rollbackSavepoint(name, tokens);
      context.rollbackOnly = previousRollbackOnly;
      throw new TransactionException("nested transaction failed", ex);
    } finally {
      context.depth--;
    }
  }

  private static void rollbackToSavepointQuietly(
      Connection connection, Savepoint savepoint, Throwable primary) {
    try {
      connection.rollback(savepoint);
    } catch (SQLException rollbackEx) {
      primary.addSuppressed(rollbackEx);
    }
    try {
      connection.releaseSavepoint(savepoint);
    } catch (SQLException releaseEx) {
      primary.addSuppressed(releaseEx);
    }
  }

  private <T> T participate(TxContext context, TransactionCallback<T> callback) {
    if (!context.active) {
      throw new TransactionException("transaction is not active");
    }
    context.depth++;
    try {
      return callback.execute(new JdbcDataSession(this, context));
    } catch (RuntimeException | Error ex) {
      context.rollbackOnly = true;
      throw ex;
    } catch (Exception ex) {
      context.rollbackOnly = true;
      throw new TransactionException("transaction failed", ex);
    } finally {
      context.depth--;
    }
  }

  private void rollbackWithSuppression(TxContext context, Throwable primary) {
    try {
      context.connection.rollback();
    } catch (SQLException rollbackEx) {
      if (primary != null) primary.addSuppressed(rollbackEx);
      else {
        throw new TransactionException(
            "transaction rollback failed",
            rollbackEx,
            rollbackEx.getSQLState(),
            rollbackEx.getErrorCode());
      }
    }
  }

  private static int mapIsolation(TransactionIsolation isolation) {
    return switch (isolation) {
      case DEFAULT -> 0;
      case READ_UNCOMMITTED -> Connection.TRANSACTION_READ_UNCOMMITTED;
      case READ_COMMITTED -> Connection.TRANSACTION_READ_COMMITTED;
      case REPEATABLE_READ -> Connection.TRANSACTION_REPEATABLE_READ;
      case SERIALIZABLE -> Connection.TRANSACTION_SERIALIZABLE;
    };
  }

  private static void closeQuietly(Connection connection) {
    try {
      connection.close();
    } catch (SQLException ignored) {
    }
  }

  SqlOperations transactionalOperations(TxContext context) {
    return new JdbcSqlOperations(
        new JdbcConnectionScope() {
          @Override
          public Connection acquire() {
            if (!context.active) {
              throw new TransactionException("transaction session is no longer active");
            }
            return context.connection;
          }

          @Override
          public void release(Connection connection) {
            // The owning transaction releases the connection after commit/rollback.
          }
        },
        context.timeout,
        context.fetchSize,
        context.typeHandlers,
        sqlListener,
        context.readOnly);
  }

  private void ensureOpen() {
    if (closed.get()) {
      throw new SqlExecutionException("data access is closed");
    }
  }

  @Override
  public void close() {
    closed.set(true);
  }

  private static final class TransactionState {
    boolean autoCommit;
    int isolation;
    boolean readOnly;
    boolean autoCommitChanged;
    boolean isolationChanged;
    boolean readOnlyChanged;
  }

  static final class TxContext implements TransactionContext {
    final Connection connection;
    final TransactionState original;
    final Duration timeout;
    final int fetchSize;
    final TypeHandlerRegistry typeHandlers;
    final boolean readOnly;
    final Map<String, Savepoint> savepoints = new LinkedHashMap<>();
    final Map<String, Map<TransactionSynchronization, Object>> savepointTokens =
        new LinkedHashMap<>();
    private final Map<Class<?>, Object> resources = new LinkedHashMap<>();
    private final List<TransactionSynchronization> synchronizations = new ArrayList<>();
    int nestedCounter;
    int depth = 1;
    boolean rollbackOnly;
    volatile boolean active = true;

    TxContext(
        Connection connection,
        TransactionState original,
        Duration timeout,
        int fetchSize,
        TypeHandlerRegistry typeHandlers,
        boolean readOnly) {
      this.connection = connection;
      this.original = original;
      this.timeout = timeout;
      this.fetchSize = fetchSize;
      this.typeHandlers = typeHandlers;
      this.readOnly = readOnly;
    }

    @Override
    public boolean isReadOnly() {
      return readOnly;
    }

    @Override
    public synchronized <T> Optional<T> getResource(Class<T> type) {
      Objects.requireNonNull(type, "type");
      return Optional.ofNullable(type.cast(resources.get(type)));
    }

    @Override
    public synchronized <T> void setResource(Class<T> type, T resource) {
      Objects.requireNonNull(type, "type");
      Objects.requireNonNull(resource, "resource");
      resources.put(type, resource);
    }

    @Override
    public synchronized void registerSynchronization(TransactionSynchronization synchronization) {
      Objects.requireNonNull(synchronization, "synchronization");
      if (!active) {
        throw new TransactionException("transaction is no longer active");
      }
      synchronizations.add(synchronization);
    }

    synchronized List<TransactionSynchronization> synchronizationsSnapshot() {
      return List.copyOf(synchronizations);
    }

    /** Captures a rollback token from every synchronization when a savepoint is created. */
    Map<TransactionSynchronization, Object> captureSavepoint(String name) {
      Map<TransactionSynchronization, Object> tokens = new LinkedHashMap<>();
      for (TransactionSynchronization synchronization : synchronizationsSnapshot()) {
        tokens.put(synchronization, synchronization.beforeSavepoint(name));
      }
      return tokens;
    }

    /** Notifies synchronizations that a savepoint was released after a successful nested scope. */
    void releaseSavepoint(String name, Map<TransactionSynchronization, Object> tokens) {
      for (Map.Entry<TransactionSynchronization, Object> entry : tokens.entrySet()) {
        entry.getKey().afterSavepointRelease(name, entry.getValue());
      }
    }

    /** Notifies synchronizations that the connection was rolled back to a savepoint. */
    void rollbackSavepoint(String name, Map<TransactionSynchronization, Object> tokens) {
      for (Map.Entry<TransactionSynchronization, Object> entry : tokens.entrySet()) {
        entry.getKey().afterSavepointRollback(name, entry.getValue(), false);
      }
    }
  }

  /** Builder for {@link JdbcDataAccess}. */
  public static final class Builder {
    private final DataSource dataSource;
    private int fetchSize = 256;
    private TypeHandlerRegistry typeHandlers = new TypeHandlerRegistry();
    private SqlListener sqlListener;

    private Builder(DataSource dataSource) {
      this.dataSource = dataSource;
    }

    public Builder fetchSize(int fetchSize) {
      if (fetchSize <= 0) {
        throw new DataConfigurationException("fetchSize must be greater than zero");
      }
      this.fetchSize = fetchSize;
      return this;
    }

    public Builder typeHandlers(TypeHandlerRegistry typeHandlers) {
      this.typeHandlers = Objects.requireNonNull(typeHandlers, "typeHandlers");
      return this;
    }

    public <T> Builder registerTypeHandler(Class<T> type, io.lithe.data.TypeHandler<T> handler) {
      this.typeHandlers.register(type, handler);
      return this;
    }

    public Builder sqlListener(SqlListener sqlListener) {
      this.sqlListener = Objects.requireNonNull(sqlListener, "sqlListener");
      return this;
    }

    public JdbcDataAccess build() {
      return new JdbcDataAccess(this);
    }
  }
}
