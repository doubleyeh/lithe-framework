package io.nova.transaction;

/** Handle representing one transactional scope. */
public interface TransactionStatus {

  boolean isNewTransaction();

  boolean isCompleted();

  boolean isRollbackOnly();

  void setRollbackOnly();
}
