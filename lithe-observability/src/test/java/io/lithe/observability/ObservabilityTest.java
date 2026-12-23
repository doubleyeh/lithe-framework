package io.lithe.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.common.HttpMethod;
import io.lithe.config.Config;
import io.lithe.config.ConfigSources;
import io.lithe.core.ApplicationState;
import io.lithe.observability.logging.LitheLogger;
import io.lithe.observability.logging.LitheLoggerFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ObservabilityTest {

  record LogEntry(String level, String message, Throwable cause) {}

  private static final class RecordingFactory implements LitheLoggerFactory {
    final List<LogEntry> entries = new ArrayList<>();

    @Override
    public LitheLogger getLogger(String name) {
      return new LitheLogger() {
        @Override
        public void debug(String message) {
          entries.add(new LogEntry("DEBUG", message, null));
        }

        @Override
        public void debug(String message, Throwable cause) {
          entries.add(new LogEntry("DEBUG", message, cause));
        }

        @Override
        public void info(String message) {
          entries.add(new LogEntry("INFO", message, null));
        }

        @Override
        public void info(String message, Throwable cause) {
          entries.add(new LogEntry("INFO", message, cause));
        }

        @Override
        public void warn(String message) {
          entries.add(new LogEntry("WARN", message, null));
        }

        @Override
        public void warn(String message, Throwable cause) {
          entries.add(new LogEntry("WARN", message, cause));
        }

        @Override
        public void error(String message) {
          entries.add(new LogEntry("ERROR", message, null));
        }

        @Override
        public void error(String message, Throwable cause) {
          entries.add(new LogEntry("ERROR", message, cause));
        }
      };
    }
  }

  @Test
  void bindsObservabilityConfigAndValidates() {
    Config config =
        Config.builder()
            .addSource(
                ConfigSources.programmatic(
                    Map.of(
                        "lithe.observability.request-id-enabled", "false",
                        "lithe.observability.request-id-header", "X-Correlation-Id",
                        "lithe.observability.log-requests", "false",
                        "lithe.observability.log-errors", "false",
                        "lithe.observability.slow-request-threshold", "250ms",
                        "lithe.observability.metrics-enabled", "false")))
            .build();
    ObservabilityConfig bound = config.bind(ObservabilityConfig.class, "lithe.observability");
    assertFalse(bound.requestIdEnabled());
    assertEquals("X-Correlation-Id", bound.requestIdHeader());
    assertFalse(bound.logRequests());
    assertFalse(bound.logErrors());
    assertEquals(Duration.ofMillis(250), bound.slowRequestThreshold());
    assertFalse(bound.metricsEnabled());

    ObservabilityConfig defaults = ObservabilityConfig.defaults();
    assertTrue(defaults.requestIdEnabled());
    assertEquals("X-Request-Id", defaults.requestIdHeader());
    assertEquals(Duration.ofSeconds(1), defaults.slowRequestThreshold());
    assertThrows(
        IllegalArgumentException.class,
        () -> ObservabilityConfig.builder().requestIdHeader(" ").build());
    assertThrows(
        IllegalArgumentException.class,
        () -> ObservabilityConfig.builder().slowRequestThreshold(Duration.ZERO).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> ObservabilityConfig.builder().requestIdHeader("Bad\r\nHeader").build());
  }

  @Test
  void requestIdsValidateGenerateAndContextClears() {
    assertTrue(RequestIds.isValid("req-123_x.y"));
    assertFalse(RequestIds.isValid(null));
    assertFalse(RequestIds.isValid(""));
    assertFalse(RequestIds.isValid("bad id!"));
    assertFalse(RequestIds.isValid("a".repeat(129)));
    assertEquals("incoming-id", RequestIds.resolveIncoming("incoming-id"));
    String generated = RequestIds.resolveIncoming("invalid id");
    assertTrue(RequestIds.isValid(generated));
    assertFalse(generated.equals("invalid id"));

    ObservabilityContextHolder.clear();
    assertTrue(ObservabilityContextHolder.requestId().isEmpty());
    ObservabilityContextHolder.setRequestId("abc");
    assertEquals("abc", ObservabilityContextHolder.requestId().orElseThrow());
    ObservabilityContextHolder.clear();
    assertTrue(ObservabilityContextHolder.requestId().isEmpty());
  }

  @Test
  void metricsAggregateCountsAndDurations() {
    InMemoryMetrics metrics = new InMemoryMetrics();
    metrics.recordRequest(HttpMethod.GET, 200, Duration.ofMillis(10));
    metrics.recordRequest(HttpMethod.GET, 500, Duration.ofMillis(30));
    metrics.recordRequest(HttpMethod.POST, 201, Duration.ofMillis(20));
    MetricsSnapshot snapshot = metrics.snapshot();
    assertEquals(3, snapshot.totalRequests());
    assertEquals(1L, snapshot.statusCounts().get(200));
    assertEquals(1L, snapshot.statusCounts().get(500));
    assertEquals(1L, snapshot.statusCounts().get(201));
    assertEquals(2L, snapshot.methodCounts().get("GET"));
    assertEquals(1L, snapshot.methodCounts().get("POST"));
    assertEquals(Duration.ofMillis(60), snapshot.totalDuration());
    assertEquals(Duration.ofMillis(30), snapshot.maxDuration());
    metrics.reset();
    assertEquals(0, metrics.snapshot().totalRequests());
  }

  @Test
  void runtimeStatusTrackerLogsTransitionsAndTracksStatus() {
    RecordingFactory factory = new RecordingFactory();
    Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    RuntimeStatusTracker tracker = new RuntimeStatusTracker(factory, clock);
    assertEquals(ApplicationState.NEW, tracker.status().state());
    assertEquals(Duration.ZERO, tracker.status().uptime());
    tracker.onStateChanged(ApplicationState.NEW, ApplicationState.RUNNING);
    tracker.onStateChanged(ApplicationState.RUNNING, ApplicationState.FAILED);
    assertEquals(ApplicationState.FAILED, tracker.status().state());
    assertEquals(2, factory.entries.size());
    assertEquals("INFO", factory.entries.get(0).level());
    assertTrue(factory.entries.get(0).message().contains("NEW -> RUNNING"));
    assertEquals("ERROR", factory.entries.get(1).level());
    assertTrue(factory.entries.get(1).message().contains("RUNNING -> FAILED"));
  }
}
