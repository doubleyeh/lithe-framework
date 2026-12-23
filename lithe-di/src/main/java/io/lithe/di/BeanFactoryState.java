package io.lithe.di;

/** Lifecycle state of a bean container. */
public enum BeanFactoryState {
  NEW,
  INITIALIZING,
  READY,
  STOPPING,
  STOPPED,
  FAILED
}
