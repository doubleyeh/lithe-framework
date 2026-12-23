package io.lithe.data;

import java.time.Duration;

/** Explicit transaction boundary with defined propagation behaviors. */
public interface DataTransaction {

  default <T> T required(TransactionCallback<T> callback) {
    return execute(TransactionDefinition.of(TransactionPropagation.REQUIRED), callback);
  }

  default <T> T requiresNew(TransactionCallback<T> callback) {
    return execute(TransactionDefinition.of(TransactionPropagation.REQUIRES_NEW), callback);
  }

  default <T> T nested(TransactionCallback<T> callback) {
    return execute(TransactionDefinition.of(TransactionPropagation.NESTED), callback);
  }

  default <T> T supports(TransactionCallback<T> callback) {
    return execute(TransactionDefinition.of(TransactionPropagation.SUPPORTS), callback);
  }

  default <T> T mandatory(TransactionCallback<T> callback) {
    return execute(TransactionDefinition.of(TransactionPropagation.MANDATORY), callback);
  }

  default <T> T never(TransactionCallback<T> callback) {
    return execute(TransactionDefinition.of(TransactionPropagation.NEVER), callback);
  }

  default <T> T execute(TransactionPropagation propagation, TransactionCallback<T> callback) {
    return execute(TransactionDefinition.of(propagation), callback);
  }

  default <T> T execute(
      TransactionPropagation propagation,
      TransactionIsolation isolation,
      boolean readOnly,
      Duration timeout,
      TransactionCallback<T> callback) {
    return execute(
        TransactionDefinition.builder()
            .propagation(propagation)
            .isolation(isolation)
            .readOnly(readOnly)
            .timeout(timeout)
            .build(),
        callback);
  }

  <T> T execute(TransactionDefinition definition, TransactionCallback<T> callback);
}
