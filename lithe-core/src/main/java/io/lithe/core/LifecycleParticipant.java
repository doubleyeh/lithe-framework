package io.lithe.core;

/** Observer notified on every application state transition. */
@FunctionalInterface
public interface LifecycleParticipant {
  void onStateChanged(ApplicationState from, ApplicationState to);
}
