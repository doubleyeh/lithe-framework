package io.lithe.http;

/** Lifecycle state of an HTTP server runtime. */
public enum HttpServerState {
  NEW,
  RUNNING,
  STOPPING,
  STOPPED,
  FAILED
}
