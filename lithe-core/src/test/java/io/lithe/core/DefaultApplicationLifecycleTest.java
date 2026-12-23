package io.lithe.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DefaultApplicationLifecycleTest {

  @Test
  void runsComponentsInOrderAndClosesInReverseOrder() {
    List<String> events = new ArrayList<>();
    DefaultApplicationLifecycle lifecycle = new DefaultApplicationLifecycle(Duration.ofSeconds(1));
    lifecycle.register(
        new ApplicationComponent() {
          @Override
          public String name() {
            return "first";
          }

          @Override
          public void initialize() {
            events.add("init:first");
          }

          @Override
          public void start() {
            events.add("start:first");
          }

          @Override
          public void stopAccepting() {
            events.add("stopAccepting:first");
          }

          @Override
          public void close() {
            events.add("close:first");
          }
        });
    lifecycle.register(
        new ApplicationComponent() {
          @Override
          public String name() {
            return "second";
          }

          @Override
          public void initialize() {
            events.add("init:second");
          }

          @Override
          public void start() {
            events.add("start:second");
          }

          @Override
          public void close() {
            events.add("close:second");
          }
        });

    lifecycle.start();
    assertEquals(ApplicationState.RUNNING, lifecycle.state());
    lifecycle.stop();
    assertEquals(ApplicationState.STOPPED, lifecycle.state());
    assertEquals(
        List.of(
            "init:first",
            "init:second",
            "start:first",
            "start:second",
            "stopAccepting:first",
            "close:second",
            "close:first"),
        events);

    lifecycle.stop();
    assertEquals(ApplicationState.STOPPED, lifecycle.state());
  }

  @Test
  void startupFailureClosesInitializedComponentsAndFails() {
    List<String> events = new ArrayList<>();
    DefaultApplicationLifecycle lifecycle = new DefaultApplicationLifecycle(Duration.ofSeconds(1));
    lifecycle.register(
        new ApplicationComponent() {
          @Override
          public String name() {
            return "good";
          }

          @Override
          public void initialize() {
            events.add("init:good");
          }

          @Override
          public void start() {}

          @Override
          public void close() {
            events.add("close:good");
          }
        });
    lifecycle.register(
        new ApplicationComponent() {
          @Override
          public String name() {
            return "bad";
          }

          @Override
          public void initialize() {
            events.add("init:bad");
            throw new IllegalStateException("boom");
          }

          @Override
          public void start() {}

          @Override
          public void close() {}
        });

    LitheLifecycleException ex = assertThrows(LitheLifecycleException.class, lifecycle::start);
    assertEquals("boom", ex.getCause().getMessage());
    assertEquals(ApplicationState.FAILED, lifecycle.state());
    assertEquals(List.of("init:good", "init:bad", "close:good"), events);
    assertThrows(IllegalStateException.class, lifecycle::start);
    lifecycle.stop();
    assertEquals(ApplicationState.STOPPED, lifecycle.state());
  }

  @Test
  void enforcesRegistrationRulesAndNotifiesParticipants() {
    DefaultApplicationLifecycle lifecycle = new DefaultApplicationLifecycle(Duration.ofSeconds(1));
    List<String> transitions = new ArrayList<>();
    lifecycle.register((from, to) -> transitions.add(from + "->" + to));
    ApplicationComponent component =
        new ApplicationComponent() {
          @Override
          public String name() {
            return "c";
          }

          @Override
          public void initialize() {}

          @Override
          public void start() {}

          @Override
          public void close() {}
        };
    lifecycle.register(component);
    assertThrows(IllegalStateException.class, () -> lifecycle.register(component));
    lifecycle.start();
    assertThrows(
        IllegalStateException.class,
        () ->
            lifecycle.register(
                new ApplicationComponent() {
                  @Override
                  public String name() {
                    return "late";
                  }

                  @Override
                  public void initialize() {}

                  @Override
                  public void start() {}

                  @Override
                  public void close() {}
                }));
    assertThrows(IllegalStateException.class, lifecycle::start);
    lifecycle.stop(Duration.ofSeconds(1));
    assertEquals(ApplicationState.STOPPED, lifecycle.state());
    assertEquals(
        List.of(
            "NEW->INITIALIZING",
            "INITIALIZING->INITIALIZED",
            "INITIALIZED->STARTING",
            "STARTING->RUNNING",
            "RUNNING->STOPPING",
            "STOPPING->STOPPED"),
        transitions);
  }
}
