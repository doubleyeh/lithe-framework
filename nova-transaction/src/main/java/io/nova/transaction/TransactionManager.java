package io.nova.transaction;

import io.nova.jdbc.NovaDataException;

/** Transaction boundary SPI. */
public interface TransactionManager {

  TransactionStatus begin();

  void commit(TransactionStatus status);

  void rollback(TransactionStatus status);

  default <T> T execute(TransactionCallback<T> callback) {
    java.util.Objects.requireNonNull(callback, "callback");
    TransactionStatus status = begin();
    try {
      T result = callback.doInTransaction();
      commit(status);
      return result;
    } catch (RuntimeException | Error ex) {
      if (!status.isCompleted()) {
        try {
          rollback(status);
        } catch (RuntimeException rollbackFailure) {
          ex.addSuppressed(rollbackFailure);
        }
      }
      throw ex;
    } catch (Exception ex) {
      if (!status.isCompleted()) {
        try {
          rollback(status);
        } catch (RuntimeException rollbackFailure) {
          ex.addSuppressed(rollbackFailure);
        }
      }
      throw new NovaDataException(
          NovaDataException.Reason.TRANSACTION_FAILED, "transaction failed", ex);
    }
  }
}
