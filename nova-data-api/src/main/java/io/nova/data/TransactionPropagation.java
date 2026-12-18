package io.nova.data;

/** Transaction propagation semantics. */
public enum TransactionPropagation {
  REQUIRED,
  REQUIRES_NEW,
  NESTED,
  SUPPORTS,
  MANDATORY,
  NEVER
}
