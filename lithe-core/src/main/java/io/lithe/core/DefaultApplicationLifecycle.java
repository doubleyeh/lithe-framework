package io.lithe.core;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

/** Default Core lifecycle implementation with reverse-order cleanup and shared stop deadline. */
public final class DefaultApplicationLifecycle implements ApplicationLifecycle {

  private final ReentrantLock lock = new ReentrantLock();
  private final Duration shutdownTimeout;
  private final List<ApplicationComponent> components = new ArrayList<>();
  private final Set<String> componentNames = new HashSet<>();
  private final List<LifecycleParticipant> participants = new ArrayList<>();
  private volatile ApplicationState state = ApplicationState.NEW;

  public DefaultApplicationLifecycle(Duration shutdownTimeout) {
    Objects.requireNonNull(shutdownTimeout, "shutdownTimeout");
    if (shutdownTimeout.isZero() || shutdownTimeout.isNegative()) {
      throw new IllegalArgumentException("shutdownTimeout must be greater than 0");
    }
    this.shutdownTimeout = shutdownTimeout;
  }

  @Override
  public ApplicationState state() {
    return state;
  }

  @Override
  public void register(ApplicationComponent component) {
    Objects.requireNonNull(component, "component");
    lock.lock();
    try {
      if (state != ApplicationState.NEW) {
        throw new IllegalStateException("components can only be registered in NEW state");
      }
      String name = Objects.requireNonNull(component.name(), "component name");
      if (name.isEmpty()) {
        throw new IllegalArgumentException("component name must not be empty");
      }
      if (!componentNames.add(name)) {
        throw new IllegalStateException("duplicate component name: " + name);
      }
      components.add(component);
    } finally {
      lock.unlock();
    }
  }

  @Override
  public void register(LifecycleParticipant participant) {
    Objects.requireNonNull(participant, "participant");
    lock.lock();
    try {
      if (state != ApplicationState.NEW) {
        throw new IllegalStateException("participants can only be registered before start");
      }
      participants.add(participant);
    } finally {
      lock.unlock();
    }
  }

  @Override
  public void start() {
    lock.lock();
    try {
      if (state != ApplicationState.NEW) {
        throw new IllegalStateException("application can only be started once from NEW state");
      }
      List<ApplicationComponent> initialized = new ArrayList<>();
      ApplicationState previous = state;
      try {
        transition(ApplicationState.INITIALIZING);
        for (ApplicationComponent component : components) {
          component.initialize();
          initialized.add(component);
        }
        transition(ApplicationState.INITIALIZED);
        transition(ApplicationState.STARTING);
        for (ApplicationComponent component : components) {
          component.start();
        }
        transition(ApplicationState.RUNNING);
      } catch (Throwable failure) {
        cleanupAfterFailure(initialized, failure);
        transitionTo(ApplicationState.FAILED);
        if (failure instanceof Error error) {
          throw error;
        }
        throw new LitheLifecycleException("application startup failed", failure);
      }
    } finally {
      lock.unlock();
    }
  }

  private void cleanupAfterFailure(List<ApplicationComponent> initialized, Throwable primary) {
    for (int i = initialized.size() - 1; i >= 0; i--) {
      try {
        initialized.get(i).close();
      } catch (Throwable cleanupFailure) {
        primary.addSuppressed(cleanupFailure);
      }
    }
  }

  @Override
  public void stop() {
    stop(shutdownTimeout);
  }

  @Override
  public void stop(Duration timeout) {
    Objects.requireNonNull(timeout, "timeout");
    if (timeout.isZero() || timeout.isNegative()) {
      throw new IllegalArgumentException("timeout must be greater than 0");
    }
    lock.lock();
    try {
      if (state == ApplicationState.STOPPED) {
        return;
      }
      if (state == ApplicationState.NEW) {
        transitionTo(ApplicationState.STOPPED);
        return;
      }
      if (state == ApplicationState.FAILED) {
        transitionTo(ApplicationState.STOPPED);
        return;
      }
      if (state != ApplicationState.RUNNING) {
        return;
      }
      transition(ApplicationState.STOPPING);
      long deadlineNanos = System.nanoTime() + timeout.toNanos();
      for (int i = components.size() - 1; i >= 0; i--) {
        try {
          components.get(i).stopAccepting();
        } catch (Exception ignored) {
          // Continue shutdown; every component is still closed below.
        }
      }
      for (int i = components.size() - 1; i >= 0; i--) {
        long remaining = Math.max(0L, deadlineNanos - System.nanoTime());
        try {
          components.get(i).awaitDrained(Duration.ofNanos(remaining));
        } catch (Exception ignored) {
          // Continue shutdown; close() forces release.
        }
      }
      for (int i = components.size() - 1; i >= 0; i--) {
        try {
          components.get(i).close();
        } catch (Exception ignored) {
          // Best-effort cleanup for all remaining components.
        }
      }
      transitionTo(ApplicationState.STOPPED);
    } finally {
      lock.unlock();
    }
  }

  private void transition(ApplicationState next) {
    ApplicationState previous = state;
    state = next;
    notifyParticipants(previous, next);
  }

  private void transitionTo(ApplicationState next) {
    transition(next);
  }

  private void notifyParticipants(ApplicationState from, ApplicationState to) {
    for (LifecycleParticipant participant : participants) {
      try {
        participant.onStateChanged(from, to);
      } catch (RuntimeException ignored) {
        // Observer failures must not corrupt the lifecycle state machine.
      }
    }
  }
}
