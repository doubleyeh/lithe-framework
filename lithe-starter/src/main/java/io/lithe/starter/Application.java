package io.lithe.starter;

import io.lithe.config.Config;
import io.lithe.core.ApplicationContext;
import io.lithe.core.ApplicationState;
import java.time.Duration;

/** Public handle for a built LITHE application. */
public interface Application {

  /** Starts the application and blocks until RUNNING or failure. */
  void start();

  /** Stops the application using its configured shutdown timeout. */
  void stop();

  /** Stops the application using the supplied timeout; idempotent. */
  void stop(Duration timeout);

  ApplicationState state();

  /** Returns the application context holding lifecycle and bean factory. */
  ApplicationContext context();

  /** Returns the immutable application configuration. */
  Config config();

  /** Returns actual bound port; valid after successful start. */
  int port();
}
