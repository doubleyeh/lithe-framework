package io.lithe.data;

/** Callbacks invoked at transaction completion and savepoint boundaries. */
public interface TransactionSynchronization {

  /** Invoked before the transaction commits; may throw to force rollback. */
  default void beforeCommit(boolean readOnly) {}

  /** Invoked after commit or rollback; committed is true only when the commit succeeded. */
  default void afterCompletion(boolean committed) {}

  /**
   * Invoked when a savepoint is created, so resource owners can capture a rollback token.
   *
   * @param name savepoint name
   * @return an opaque token to pass back to {@link #afterSavepointRollback(String, Object,
   *     boolean)}, or {@code null} when this synchronization has nothing to roll back
   */
  default Object beforeSavepoint(String name) {
    return null;
  }

  /**
   * Invoked when a savepoint is released (nested scope succeeded). Resource owners may discard any
   * token captured in {@link #beforeSavepoint(String)}.
   *
   * @param name savepoint name
   * @param token token returned by {@link #beforeSavepoint(String)}, possibly {@code null}
   */
  default void afterSavepointRelease(String name, Object token) {}

  /**
   * Invoked after the JDBC connection is rolled back to a savepoint. Resource owners should restore
   * the state captured in {@link #beforeSavepoint(String)} to stay consistent with the database.
   *
   * @param name savepoint name
   * @param token token returned by {@link #beforeSavepoint(String)}, possibly {@code null}
   * @param committed {@code false} when rolled back (the only mode currently used)
   */
  default void afterSavepointRollback(String name, Object token, boolean committed) {}
}
