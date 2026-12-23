package io.lithe.data;

import java.util.Optional;

/** Active transaction context bound to the current execution thread/task. */
public interface TransactionContext {

  boolean isReadOnly();

  <T> Optional<T> getResource(Class<T> type);

  <T> void setResource(Class<T> type, T resource);

  void registerSynchronization(TransactionSynchronization synchronization);
}
