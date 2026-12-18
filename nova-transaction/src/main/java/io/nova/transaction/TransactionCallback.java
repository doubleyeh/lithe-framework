package io.nova.transaction;

/** Work executed inside a transaction. */
@FunctionalInterface
public interface TransactionCallback<T> {
  T doInTransaction() throws Exception;
}
