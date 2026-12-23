package io.lithe.core;

import java.time.Duration;

/** Thread-safe application lifecycle state machine. */
public interface ApplicationLifecycle {

  ApplicationState state();

  /** Registers a component; only allowed in NEW. */
  void register(ApplicationComponent component);

  /** Registers a state observer; only allowed before start. */
  void register(LifecycleParticipant participant);

  /** Starts the application and blocks until RUNNING or failure. */
  void start() throws LitheLifecycleException;

  /** Stops using the configured default timeout. */
  void stop();

  /** Stops using the supplied timeout; idempotent. */
  void stop(Duration timeout);
}
