package io.lithe.core;

import java.time.Duration;

/** Lifecycle participant owning resources that Core initializes, starts and closes. */
public interface ApplicationComponent {

  String name();

  void initialize() throws Exception;

  void start() throws Exception;

  /** Stops accepting new work; default no-op. */
  default void stopAccepting() throws Exception {}

  /**
   * Waits for in-flight work to finish.
   *
   * @return true when drained, false on timeout
   */
  default boolean awaitDrained(Duration timeout) throws Exception {
    return true;
  }

  /** Releases all resources owned by this component; must be idempotent. */
  void close() throws Exception;
}
