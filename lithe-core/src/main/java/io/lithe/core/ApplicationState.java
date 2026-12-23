package io.lithe.core;

/** Unified lifecycle states of a NOVA application. */
public enum ApplicationState {
  NEW,
  INITIALIZING,
  INITIALIZED,
  STARTING,
  RUNNING,
  STOPPING,
  STOPPED,
  FAILED
}
