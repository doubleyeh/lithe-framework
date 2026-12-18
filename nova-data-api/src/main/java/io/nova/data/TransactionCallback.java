package io.nova.data;

/** Work executed within an explicit data transaction. */
@FunctionalInterface
public interface TransactionCallback<T> {
  T execute(DataSession session) throws Exception;
}
