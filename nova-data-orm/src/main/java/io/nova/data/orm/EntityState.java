package io.nova.data.orm;

/** Entity lifecycle state within a PersistenceContext. */
public enum EntityState {
  NEW,
  MANAGED,
  DETACHED,
  REMOVED
}
