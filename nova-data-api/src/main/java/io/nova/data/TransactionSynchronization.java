package io.nova.data;

/** Callbacks invoked at the outermost transaction completion boundary. */
public interface TransactionSynchronization {

  /** Invoked before the transaction commits; may throw to force rollback. */
  default void beforeCommit(boolean readOnly) {}

  /** Invoked after commit or rollback; committed is true only when the commit succeeded. */
  default void afterCompletion(boolean committed) {}
}
