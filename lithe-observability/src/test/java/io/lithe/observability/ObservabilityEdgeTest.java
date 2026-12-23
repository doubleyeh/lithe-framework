package io.lithe.observability;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.common.HttpMethod;
import io.lithe.observability.logging.JdkLoggerFactory;
import io.lithe.observability.logging.LitheLogger;
import io.lithe.observability.logging.LitheLoggerFactory;
import io.lithe.observability.logging.NopLoggerFactory;
import io.lithe.web.RequestContext;
import io.lithe.web.ResponseContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ObservabilityEdgeTest {

  static final class FakeRequest implements RequestContext {
    HttpMethod method = HttpMethod.GET;
    String path = "/x";
    final Map<String, String> headers = new LinkedHashMap<>();

    @Override
    public HttpMethod method() {
      return method;
    }

    @Override
    public String path() {
      return path;
    }

    @Override
    public io.lithe.router.PathParams pathParams() {
      return null;
    }

    @Override
    public String pathParam(String name) {
      return null;
    }

    @Override
    public String queryParam(String name) {
      return null;
    }

    @Override
    public List<String> queryParams(String name) {
      return List.of();
    }

    @Override
    public String header(String name) {
      for (var e : headers.entrySet()) if (e.getKey().equalsIgnoreCase(name)) return e.getValue();
      return null;
    }

    @Override
    public List<String> headers(String name) {
      return List.of();
    }

    @Override
    public long contentLength() {
      return -1;
    }

    @Override
    public byte[] body() {
      return new byte[0];
    }

    @Override
    public <T> T jsonBody(java.lang.reflect.Type type) {
      return null;
    }

    @Override
    public String remoteAddress() {
      return null;
    }
  }

  static final class FakeResponse implements ResponseContext {
    int status = 200;
    final Map<String, String> headers = new LinkedHashMap<>();

    @Override
    public void status(int code) {
      status = code;
    }

    @Override
    public int status() {
      return status;
    }

    @Override
    public void header(String name, String value) {
      headers.put(name, value);
    }

    @Override
    public void addHeader(String name, String value) {
      headers.put(name, value);
    }

    @Override
    public void text(String text) {}

    @Override
    public void json(Object value) {}

    @Override
    public void json(int code, Object value) {
      status = code;
    }

    @Override
    public void bytes(byte[] data) {}

    @Override
    public boolean isCommitted() {
      return false;
    }

    @Override
    public void abort() {}
  }

  static final class RecordingFactory implements LitheLoggerFactory {
    final List<String> lines = new ArrayList<>();

    @Override
    public LitheLogger getLogger(String name) {
      return new LitheLogger() {
        public void debug(String message) {
          lines.add("DEBUG:" + message);
        }

        public void debug(String message, Throwable cause) {
          lines.add("DEBUG:" + message);
        }

        public void info(String message) {
          lines.add("INFO:" + message);
        }

        public void info(String message, Throwable cause) {
          lines.add("INFO:" + message);
        }

        public void warn(String message) {
          lines.add("WARN:" + message);
        }

        public void warn(String message, Throwable cause) {
          lines.add("WARN:" + message);
        }

        public void error(String message) {
          lines.add("ERROR:" + message);
        }

        public void error(String message, Throwable cause) {
          lines.add("ERROR:" + message);
        }
      };
    }
  }

  @Test
  void loggerFactoriesCoverAllLevels() {
    LitheLogger jdk = JdkLoggerFactory.INSTANCE.getLogger("test.logger");
    jdk.debug("d");
    jdk.debug("d", new RuntimeException("x"));
    jdk.info("i");
    jdk.info("i", new RuntimeException("x"));
    jdk.warn("w");
    jdk.warn("w", new RuntimeException("x"));
    jdk.error("e");
    jdk.error("e", new RuntimeException("x"));
    assertThrows(NullPointerException.class, () -> JdkLoggerFactory.INSTANCE.getLogger(null));
    LitheLogger nop = NopLoggerFactory.INSTANCE.getLogger("x");
    nop.debug("d");
    nop.debug("d", null);
    nop.info("i");
    nop.info("i", null);
    nop.warn("w");
    nop.warn("w", null);
    nop.error("e");
    nop.error("e", null);
  }

  @Test
  void observabilityConfigValidationAndBuilder() {
    assertThrows(
        NullPointerException.class,
        () -> ObservabilityConfig.builder().requestIdHeader(null).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> ObservabilityConfig.builder().requestIdHeader(" ").build());
    assertThrows(
        IllegalArgumentException.class,
        () -> ObservabilityConfig.builder().requestIdHeader("a\nb").build());
    assertThrows(
        NullPointerException.class,
        () -> ObservabilityConfig.builder().slowRequestThreshold(null).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> ObservabilityConfig.builder().slowRequestThreshold(Duration.ZERO).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> ObservabilityConfig.builder().slowRequestThreshold(Duration.ofSeconds(-1)).build());
    ObservabilityConfig config =
        ObservabilityConfig.builder()
            .requestIdEnabled(false)
            .requestIdHeader("X-Id")
            .logRequests(false)
            .logErrors(false)
            .slowRequestThreshold(Duration.ofMillis(5))
            .metricsEnabled(false)
            .build();
    assertFalse(config.requestIdEnabled());
    assertEquals("X-Id", config.requestIdHeader());
    assertFalse(config.logRequests());
    assertFalse(config.logErrors());
    assertEquals(Duration.ofMillis(5), config.slowRequestThreshold());
    assertFalse(config.metricsEnabled());
    assertEquals("X-Request-Id", ObservabilityConfig.defaults().requestIdHeader());
  }

  @Test
  void middlewareLogsRequestsSlowErrorsAndMetrics() throws Exception {
    RecordingFactory logger = new RecordingFactory();
    InMemoryMetrics metrics = new InMemoryMetrics();
    ObservabilityMiddleware middleware =
        ObservabilityMiddleware.builder(ObservabilityConfig.defaults(), logger)
            .metrics(metrics)
            .build();
    FakeRequest request = new FakeRequest();
    request.path = "/ok\n";
    request.headers.put("X-Request-Id", "abc-1");
    FakeResponse response = new FakeResponse();
    middleware.apply(request, response, () -> {});
    assertEquals("abc-1", response.headers.get("X-Request-Id"));
    assertTrue(logger.lines.stream().anyMatch(l -> l.startsWith("INFO:request completed")));
    assertEquals(1, metrics.snapshot().totalRequests());

    // slow request
    RecordingFactory slowLogger = new RecordingFactory();
    ObservabilityMiddleware slow =
        ObservabilityMiddleware.builder(
                ObservabilityConfig.builder().slowRequestThreshold(Duration.ofNanos(1)).build(),
                slowLogger)
            .build();
    slow.apply(
        new FakeRequest(),
        new FakeResponse(),
        () -> {
          try {
            Thread.sleep(2);
          } catch (InterruptedException ignored) {
          }
        });
    assertTrue(slowLogger.lines.stream().anyMatch(l -> l.startsWith("WARN:slow request")));

    // exception path logs error and metrics 500
    RecordingFactory errorLogger = new RecordingFactory();
    InMemoryMetrics errorMetrics = new InMemoryMetrics();
    ObservabilityMiddleware err =
        ObservabilityMiddleware.builder(ObservabilityConfig.defaults(), errorLogger)
            .metrics(errorMetrics)
            .build();
    assertThrows(
        IllegalStateException.class,
        () ->
            err.apply(
                new FakeRequest(),
                new FakeResponse(),
                () -> {
                  throw new IllegalStateException("x");
                }));
    assertTrue(errorLogger.lines.stream().anyMatch(l -> l.startsWith("ERROR:request failed")));
    assertEquals(500, errorMetrics.snapshot().statusCounts().keySet().iterator().next());

    // Error path
    RecordingFactory errLogger2 = new RecordingFactory();
    ObservabilityMiddleware err2 =
        ObservabilityMiddleware.builder(ObservabilityConfig.defaults(), errLogger2).build();
    assertThrows(
        AssertionError.class,
        () ->
            err2.apply(
                new FakeRequest(),
                new FakeResponse(),
                () -> {
                  throw new AssertionError("bad");
                }));
    assertTrue(errLogger2.lines.stream().anyMatch(l -> l.startsWith("ERROR:request failed")));

    // requestId disabled + logRequests false + logErrors false
    RecordingFactory quiet = new RecordingFactory();
    ObservabilityMiddleware quietMw =
        ObservabilityMiddleware.builder(
                ObservabilityConfig.builder()
                    .requestIdEnabled(false)
                    .logRequests(false)
                    .logErrors(false)
                    .build(),
                quiet)
            .build();
    FakeRequest req = new FakeRequest();
    req.headers.put("X-Request-Id", "incoming");
    FakeResponse res = new FakeResponse();
    quietMw.apply(req, res, () -> {});
    assertFalse(res.headers.containsKey("X-Request-Id"));
    assertTrue(quiet.lines.isEmpty());
    assertThrows(NullPointerException.class, () -> ObservabilityMiddleware.builder(null, quiet));
    assertThrows(
        NullPointerException.class,
        () -> ObservabilityMiddleware.builder(ObservabilityConfig.defaults(), null));
  }

  @Test
  void metricsAndRequestIdsAndRuntimeStatus() {
    InMemoryMetrics metrics = new InMemoryMetrics();
    assertThrows(NullPointerException.class, () -> metrics.recordRequest(null, 200, Duration.ZERO));
    assertThrows(
        NullPointerException.class, () -> metrics.recordRequest(HttpMethod.GET, 200, null));
    metrics.recordRequest(HttpMethod.GET, 200, Duration.ofMillis(5));
    metrics.recordRequest(HttpMethod.POST, 500, Duration.ofMillis(1));
    metrics.recordRequest(HttpMethod.GET, 200, Duration.ofNanos(-5));
    MetricsSnapshot snapshot = metrics.snapshot();
    assertEquals(3, snapshot.totalRequests());
    assertEquals(5, snapshot.maxDuration().toMillis());
    metrics.reset();
    assertEquals(0, metrics.snapshot().totalRequests());

    assertTrue(RequestIds.isValid("abc-1_2.3"));
    assertFalse(RequestIds.isValid(null));
    assertFalse(RequestIds.isValid("bad value"));
    assertEquals("abc", RequestIds.resolveIncoming("abc"));
    assertNotNull(RequestIds.resolveIncoming("bad value"));
    assertNotNull(RequestIds.generate());

    Clock fixed =
        new Clock() {
          public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
          }

          public Clock withZone(java.time.ZoneId zone) {
            return this;
          }

          public Instant instant() {
            return Instant.parse("2026-01-01T00:00:10Z");
          }
        };
    RecordingFactory logger = new RecordingFactory();
    RuntimeStatusTracker tracker = new RuntimeStatusTracker(logger, fixed);
    tracker.onStateChanged(io.lithe.core.ApplicationState.NEW, null);
    tracker.onStateChanged(
        io.lithe.core.ApplicationState.NEW, io.lithe.core.ApplicationState.STARTING);
    tracker.onStateChanged(
        io.lithe.core.ApplicationState.STARTING, io.lithe.core.ApplicationState.FAILED);
    assertTrue(logger.lines.stream().anyMatch(l -> l.startsWith("INFO:")));
    assertTrue(logger.lines.stream().anyMatch(l -> l.startsWith("ERROR:")));
    assertEquals(io.lithe.core.ApplicationState.FAILED, tracker.status().state());
    assertNotNull(tracker.status().uptime());
  }
}
