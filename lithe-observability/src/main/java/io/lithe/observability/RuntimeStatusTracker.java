package io.lithe.observability;

import io.lithe.core.ApplicationState;
import io.lithe.core.LifecycleParticipant;
import io.lithe.observability.logging.NovaLogger;
import io.lithe.observability.logging.NovaLoggerFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** Lifecycle observer logging state transitions and exposing current runtime status/uptime. */
public final class RuntimeStatusTracker implements LifecycleParticipant {

  private final NovaLogger logger;
  private final Clock clock;
  private final Instant createdAt;
  private volatile ApplicationState state = ApplicationState.NEW;
  private volatile Instant changedAt;

  public RuntimeStatusTracker(NovaLoggerFactory loggerFactory) {
    this(loggerFactory, Clock.systemUTC());
  }

  public RuntimeStatusTracker(NovaLoggerFactory loggerFactory, Clock clock) {
    Objects.requireNonNull(loggerFactory, "loggerFactory");
    this.clock = Objects.requireNonNull(clock, "clock");
    this.logger = loggerFactory.getLogger(RuntimeStatusTracker.class.getName());
    this.createdAt = clock.instant();
    this.changedAt = createdAt;
  }

  @Override
  public void onStateChanged(ApplicationState from, ApplicationState to) {
    if (to == null) {
      return;
    }
    Instant now = clock.instant();
    state = to;
    changedAt = now;
    String message = "application state changed: " + from + " -> " + to;
    if (to == ApplicationState.FAILED) {
      logger.error(message);
    } else {
      logger.info(message);
    }
  }

  public RuntimeStatus status() {
    Instant now = clock.instant();
    return new RuntimeStatus(state, changedAt, Duration.between(createdAt, now));
  }
}
