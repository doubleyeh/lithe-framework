package io.lithe.data.jdbc;

import io.lithe.data.DataSession;
import io.lithe.data.SqlOperations;
import io.lithe.data.TransactionException;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.Objects;

final class JdbcDataSession implements DataSession {

  private final JdbcDataAccess access;
  private final JdbcDataAccess.TxContext context;

  JdbcDataSession(JdbcDataAccess access, JdbcDataAccess.TxContext context) {
    this.access = access;
    this.context = context;
  }

  @Override
  public SqlOperations sql() {
    ensureActive();
    return access.transactionalOperations(context);
  }

  @Override
  public boolean isActive() {
    return context.active;
  }

  @Override
  public boolean isReadOnly() {
    return context.readOnly;
  }

  @Override
  public void createSavepoint(String name) {
    ensureActive();
    Objects.requireNonNull(name, "name");
    if (name.isBlank()) throw new TransactionException("savepoint name must not be blank");
    if (context.savepoints.containsKey(name)) {
      throw new TransactionException("savepoint already exists: " + name);
    }
    try {
      context.savepoints.put(name, context.connection.setSavepoint(name));
      context.savepointTokens.put(name, context.captureSavepoint(name));
    } catch (SQLException ex) {
      throw new TransactionException(
          "failed to create savepoint", ex, ex.getSQLState(), ex.getErrorCode());
    }
  }

  @Override
  public void rollbackToSavepoint(String name) {
    ensureActive();
    Savepoint savepoint = requireSavepoint(name);
    try {
      context.connection.rollback(savepoint);
      context.rollbackSavepoint(name, context.savepointTokens.get(name));
    } catch (SQLException ex) {
      throw new TransactionException(
          "failed to roll back savepoint", ex, ex.getSQLState(), ex.getErrorCode());
    }
  }

  @Override
  public void releaseSavepoint(String name) {
    ensureActive();
    Savepoint savepoint = requireSavepoint(name);
    try {
      context.connection.releaseSavepoint(savepoint);
      context.savepoints.remove(name);
      context.releaseSavepoint(name, context.savepointTokens.remove(name));
    } catch (SQLException ex) {
      throw new TransactionException(
          "failed to release savepoint", ex, ex.getSQLState(), ex.getErrorCode());
    }
  }

  private Savepoint requireSavepoint(String name) {
    Objects.requireNonNull(name, "name");
    Savepoint savepoint = context.savepoints.get(name);
    if (savepoint == null) {
      throw new TransactionException("unknown savepoint: " + name);
    }
    return savepoint;
  }

  private void ensureActive() {
    if (!context.active) {
      throw new TransactionException("transaction session is no longer active");
    }
  }
}
