package io.nova.transaction;

import io.nova.jdbc.ConnectionBinding;
import io.nova.jdbc.ConnectionProvider;
import io.nova.jdbc.NovaDataException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;

/** Local JDBC transaction manager with REQUIRED-style nested participation on the same thread. */
public final class JdbcTransactionManager implements TransactionManager {

  private final ConnectionProvider connectionProvider;
  private final ThreadLocal<State> current = new ThreadLocal<>();

  public JdbcTransactionManager(ConnectionProvider connectionProvider) {
    this.connectionProvider = Objects.requireNonNull(connectionProvider, "connectionProvider");
  }

  @Override
  public TransactionStatus begin() {
    State existing = current.get();
    if (existing != null) {
      existing.depth++;
      return new JdbcTransactionStatus(existing, false);
    }
    Connection connection;
    try {
      connection = connectionProvider.getConnection();
    } catch (SQLException ex) {
      throw new NovaDataException(
          NovaDataException.Reason.CONNECTION_FAILED,
          "failed to acquire connection for transaction",
          ex);
    }
    try {
      connection.setAutoCommit(false);
    } catch (SQLException ex) {
      closeQuietly(connection);
      throw new NovaDataException(
          NovaDataException.Reason.TRANSACTION_FAILED, "failed to start transaction", ex);
    }
    State state = new State(connection);
    current.set(state);
    ConnectionBinding.bind(connection);
    return new JdbcTransactionStatus(state, true);
  }

  @Override
  public void commit(TransactionStatus status) {
    JdbcTransactionStatus tx = validate(status);
    State state = tx.state;
    if (tx.completed) {
      throw new NovaDataException(
          NovaDataException.Reason.TRANSACTION_FAILED, "transaction is already completed");
    }
    if (state != current.get()) {
      throw new NovaDataException(
          NovaDataException.Reason.TRANSACTION_FAILED,
          "transaction is not active on the current thread");
    }
    tx.completed = true;
    if (!tx.newTransaction) {
      state.depth--;
      return;
    }
    if (state.depth != 1) {
      tx.completed = false;
      throw new NovaDataException(
          NovaDataException.Reason.TRANSACTION_FAILED, "nested transactions are still active");
    }
    if (state.rollbackOnly) {
      rollbackPhysical(state);
      cleanup(state);
      throw new NovaDataException(
          NovaDataException.Reason.TRANSACTION_FAILED, "transaction is marked rollback-only");
    }
    try {
      state.connection.commit();
    } catch (SQLException ex) {
      rollbackQuietly(state.connection);
      cleanup(state);
      throw new NovaDataException(
          NovaDataException.Reason.TRANSACTION_FAILED, "transaction commit failed", ex);
    }
    cleanup(state);
  }

  @Override
  public void rollback(TransactionStatus status) {
    JdbcTransactionStatus tx = validate(status);
    State state = tx.state;
    if (tx.completed) {
      throw new NovaDataException(
          NovaDataException.Reason.TRANSACTION_FAILED, "transaction is already completed");
    }
    if (state != current.get()) {
      throw new NovaDataException(
          NovaDataException.Reason.TRANSACTION_FAILED,
          "transaction is not active on the current thread");
    }
    tx.completed = true;
    if (!tx.newTransaction) {
      state.rollbackOnly = true;
      state.depth--;
      return;
    }
    if (state.depth != 1) {
      throw new NovaDataException(
          NovaDataException.Reason.TRANSACTION_FAILED, "nested transactions are still active");
    }
    rollbackPhysical(state);
    cleanup(state);
  }

  private void rollbackPhysical(State state) {
    try {
      state.connection.rollback();
    } catch (SQLException ex) {
      throw new NovaDataException(
          NovaDataException.Reason.TRANSACTION_FAILED, "transaction rollback failed", ex);
    }
  }

  private static void rollbackQuietly(Connection connection) {
    try {
      connection.rollback();
    } catch (SQLException ignored) {
    }
  }

  private void cleanup(State state) {
    if (current.get() == state) {
      current.remove();
      ConnectionBinding.unbind();
    }
    Connection connection = state.connection;
    try {
      if (!connection.isClosed() && !connection.getAutoCommit()) {
        connection.setAutoCommit(true);
      }
    } catch (SQLException ignored) {
    }
    closeQuietly(connection);
  }

  private static void closeQuietly(Connection connection) {
    try {
      connection.close();
    } catch (SQLException ignored) {
    }
  }

  private static JdbcTransactionStatus validate(TransactionStatus status) {
    Objects.requireNonNull(status, "status");
    if (!(status instanceof JdbcTransactionStatus tx)) {
      throw new NovaDataException(
          NovaDataException.Reason.TRANSACTION_FAILED, "unknown transaction status implementation");
    }
    return tx;
  }

  private static final class State {
    final Connection connection;
    int depth = 1;
    boolean rollbackOnly;

    private State(Connection connection) {
      this.connection = connection;
    }
  }

  private static final class JdbcTransactionStatus implements TransactionStatus {
    final State state;
    final boolean newTransaction;
    boolean completed;

    private JdbcTransactionStatus(State state, boolean newTransaction) {
      this.state = state;
      this.newTransaction = newTransaction;
    }

    @Override
    public boolean isNewTransaction() {
      return newTransaction;
    }

    @Override
    public boolean isCompleted() {
      return completed;
    }

    @Override
    public boolean isRollbackOnly() {
      return state.rollbackOnly;
    }

    @Override
    public void setRollbackOnly() {
      state.rollbackOnly = true;
    }
  }
}
