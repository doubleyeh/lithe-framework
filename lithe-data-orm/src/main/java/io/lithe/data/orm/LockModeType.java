package io.lithe.data.orm;

/** Lock modes supported by EntityManager.find and EntityManager.lock. */
public enum LockModeType {
  PESSIMISTIC_READ,
  PESSIMISTIC_WRITE
}
