package io.lithe.data;

/** Database transaction isolation levels independent of JDBC constants. */
public enum TransactionIsolation {
  DEFAULT,
  READ_UNCOMMITTED,
  READ_COMMITTED,
  REPEATABLE_READ,
  SERIALIZABLE
}
