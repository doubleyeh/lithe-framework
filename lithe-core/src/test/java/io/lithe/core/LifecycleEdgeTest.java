package io.lithe.core;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class LifecycleEdgeTest {

  static ApplicationComponent component(
      String name, Runnable init, Runnable start, Runnable stopAccepting, Runnable close) {
    return new ApplicationComponent() {
      public String name() {
        return name;
      }

      public void initialize() {
        if (init != null) init.run();
      }

      public void start() {
        if (start != null) start.run();
      }

      public void stopAccepting() {
        if (stopAccepting != null) stopAccepting.run();
      }

      public void close() {
        if (close != null) close.run();
      }
    };
  }

  @Test
  void validatesArgumentsAndRegistrationStates() {
    assertThrows(NullPointerException.class, () -> new DefaultApplicationLifecycle(null));
    assertThrows(
        IllegalArgumentException.class, () -> new DefaultApplicationLifecycle(Duration.ZERO));
    assertThrows(
        IllegalArgumentException.class,
        () -> new DefaultApplicationLifecycle(Duration.ofSeconds(-1)));
    DefaultApplicationLifecycle lc = new DefaultApplicationLifecycle(Duration.ofSeconds(1));
    assertThrows(NullPointerException.class, () -> lc.register((ApplicationComponent) null));
    assertThrows(NullPointerException.class, () -> lc.register((LifecycleParticipant) null));
    ApplicationComponent nullName =
        new ApplicationComponent() {
          public String name() {
            return null;
          }

          public void initialize() {}

          public void start() {}

          public void close() {}
        };
    assertThrows(NullPointerException.class, () -> lc.register(nullName));
    ApplicationComponent emptyName =
        new ApplicationComponent() {
          public String name() {
            return "";
          }

          public void initialize() {}

          public void start() {}

          public void close() {}
        };
    assertThrows(IllegalArgumentException.class, () -> lc.register(emptyName));
    lc.register(component("a", null, null, null, null));
    assertThrows(
        IllegalStateException.class, () -> lc.register(component("a", null, null, null, null)));

    // stop on NEW
    lc.stop();
    assertEquals(ApplicationState.STOPPED, lc.state());
    assertThrows(IllegalArgumentException.class, () -> lc.stop(Duration.ZERO));
    assertThrows(IllegalArgumentException.class, () -> lc.stop(Duration.ofSeconds(-1)));
    assertThrows(NullPointerException.class, () -> lc.stop(null));
  }

  @Test
  void participantRegistrationAfterStartAndRuntimeExceptionsAreIsolated() {
    DefaultApplicationLifecycle lc = new DefaultApplicationLifecycle(Duration.ofSeconds(1));
    lc.register(
        (from, to) -> {
          throw new IllegalStateException("observer fail");
        });
    lc.register(component("a", null, null, null, null));
    lc.start();
    assertEquals(ApplicationState.RUNNING, lc.state());
    assertThrows(IllegalStateException.class, () -> lc.register((from, to) -> {}));
    lc.stop();
    assertEquals(ApplicationState.STOPPED, lc.state());
  }

  @Test
  void startupErrorFailureCleanupSuppressionAndShutdownExceptions() {
    DefaultApplicationLifecycle lc = new DefaultApplicationLifecycle(Duration.ofSeconds(1));
    lc.register(
        component(
            "good",
            null,
            null,
            null,
            () -> {
              throw new IllegalStateException("close fail");
            }));
    lc.register(
        component(
            "bad",
            () -> {
              throw new AssertionError("fatal");
            },
            null,
            null,
            null));
    AssertionError error = assertThrows(AssertionError.class, lc::start);
    assertEquals(1, error.getSuppressed().length);
    assertEquals(ApplicationState.FAILED, lc.state());
    lc.stop();
    assertEquals(ApplicationState.STOPPED, lc.state());

    // stop ignores component exceptions
    DefaultApplicationLifecycle lc2 = new DefaultApplicationLifecycle(Duration.ofSeconds(1));
    lc2.register(
        component(
            "a",
            null,
            null,
            () -> {
              throw new RuntimeException("stopAccepting");
            },
            () -> {
              throw new RuntimeException("close");
            }));
    lc2.register(
        new ApplicationComponent() {
          public String name() {
            return "b";
          }

          public void initialize() {}

          public void start() {}

          public boolean awaitDrained(Duration timeout) {
            throw new RuntimeException("await");
          }

          public void close() {}
        });
    lc2.start();
    lc2.stop(Duration.ofMillis(10));
    assertEquals(ApplicationState.STOPPED, lc2.state());

    // stop during STARTING is a no-op (state != RUNNING)
    DefaultApplicationLifecycle[] holder = new DefaultApplicationLifecycle[1];
    DefaultApplicationLifecycle lc3 = new DefaultApplicationLifecycle(Duration.ofSeconds(1));
    holder[0] = lc3;
    lc3.register(
        component(
            "a",
            null,
            () -> {
              if (holder[0].state() == ApplicationState.STARTING) {
                holder[0].stop();
              }
            },
            null,
            null));
    lc3.start();
  }
}
