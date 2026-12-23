package io.lithe.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.common.HttpMethod;
import io.lithe.core.ApplicationState;
import io.lithe.http.HttpServerConfig;
import io.lithe.observability.InMemoryMetrics;
import io.lithe.observability.MetricsSnapshot;
import io.lithe.observability.ObservabilityConfig;
import io.lithe.observability.ObservabilityContextHolder;
import io.lithe.observability.ObservabilityMiddleware;
import io.lithe.observability.RequestIds;
import io.lithe.observability.RuntimeStatusTracker;
import io.lithe.observability.logging.LitheLogger;
import io.lithe.observability.logging.LitheLoggerFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

class StarterObservabilityIntegrationTest {

  record LogEntry(String level, String message, Throwable cause) {}

  static final class RecordingFactory implements LitheLoggerFactory {
    final List<LogEntry> entries = new CopyOnWriteArrayList<>();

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

    boolean contains(String level, String fragment) {
      return entries.stream()
          .anyMatch(e -> e.level().equals(level) && e.message().contains(fragment));
    }
  }

  private static HttpServerConfig serverConfig() {
    return HttpServerConfig.builder()
        .host("127.0.0.1")
        .port(0)
        .shutdownTimeout(Duration.ofSeconds(2))
        .build();
  }

  @Test
  void logsRequestsCorrelatesIdsCollectsMetricsAndTracksRuntime() throws Exception {
    RecordingFactory logs = new RecordingFactory();
    InMemoryMetrics metrics = new InMemoryMetrics();
    RuntimeStatusTracker tracker = new RuntimeStatusTracker(logs);
    ObservabilityConfig observability =
        ObservabilityConfig.builder().slowRequestThreshold(Duration.ofMillis(10)).build();
    Application app =
        Lithe.create()
            .httpServerConfig(serverConfig())
            .use(ObservabilityMiddleware.builder(observability, logs).metrics(metrics).build())
            .get("/ok", (req, res) -> res.text("ok"))
            .get(
                "/slow",
                (req, res) -> {
                  try {
                    Thread.sleep(40);
                  } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                  }
                  res.text("slow");
                })
            .get(
                "/fail",
                (req, res) -> {
                  throw new IllegalStateException("boom-observability");
                })
            .build();
    app.context().register(tracker);
    app.start();
    try {
      int port = app.port();
      HttpClient client = HttpClient.newHttpClient();

      HttpResponse<String> correlated =
          client.send(
              HttpRequest.newBuilder(
                      URI.create("http://127.0.0.1:" + port + "/ok?secret=topsecret"))
                  .header("X-Request-Id", "req-123")
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(200, correlated.statusCode());
      assertEquals("req-123", correlated.headers().firstValue("X-Request-Id").orElse(""));
      assertTrue(logs.contains("INFO", "request completed"));
      assertTrue(logs.contains("INFO", "method=GET"));
      assertTrue(logs.contains("INFO", "path=/ok"));
      assertTrue(logs.contains("INFO", "status=200"));
      assertTrue(logs.contains("INFO", "requestId=req-123"));
      assertTrue(logs.contains("INFO", "durationMs="));
      assertTrue(logs.entries.stream().noneMatch(e -> e.message().contains("topsecret")));
      assertTrue(logs.entries.stream().noneMatch(e -> e.message().contains("secret=")));

      HttpResponse<String> generated =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/ok")).GET().build(),
              HttpResponse.BodyHandlers.ofString());
      String generatedId = generated.headers().firstValue("X-Request-Id").orElse("");
      assertTrue(RequestIds.isValid(generatedId));
      assertFalse(generatedId.equals("req-123"));

      HttpResponse<String> sanitized =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/ok"))
                  .header("X-Request-Id", "bad id!")
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      String replaced = sanitized.headers().firstValue("X-Request-Id").orElse("");
      assertNotNull(replaced);
      assertTrue(RequestIds.isValid(replaced));
      assertFalse(replaced.equals("bad id!"));

      HttpResponse<String> slow =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/slow"))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(200, slow.statusCode());
      assertTrue(logs.contains("WARN", "slow request completed"));
      assertTrue(logs.contains("WARN", "path=/slow"));

      HttpResponse<String> failed =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/fail"))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(500, failed.statusCode());
      assertTrue(
          logs.entries.stream()
              .anyMatch(
                  e ->
                      e.level().equals("ERROR")
                          && e.message().contains("request failed")
                          && e.message().contains("path=/fail")
                          && e.cause() != null
                          && e.cause().getMessage().contains("boom-observability")));
      assertEquals(ApplicationState.RUNNING, tracker.status().state());
      assertTrue(tracker.status().uptime().compareTo(Duration.ZERO) >= 0);
      MetricsSnapshot snapshot = metrics.snapshot();
      assertEquals(5, snapshot.totalRequests());
      assertEquals(4L, snapshot.statusCounts().get(200));
      assertEquals(1L, snapshot.statusCounts().get(500));
      assertEquals(5L, snapshot.methodCounts().get(HttpMethod.GET.value()));
      assertTrue(snapshot.totalDuration().toNanos() > 0);
      assertTrue(snapshot.maxDuration().toNanos() > 0);
    } finally {
      app.stop();
    }
    assertEquals(ApplicationState.STOPPED, tracker.status().state());
    assertTrue(logs.contains("INFO", "STARTING -> RUNNING"));
    assertTrue(logs.contains("INFO", "STOPPING -> STOPPED"));
    assertTrue(ObservabilityContextHolder.requestId().isEmpty());
  }
}
