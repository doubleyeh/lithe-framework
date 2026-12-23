package io.lithe.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.core.ApplicationState;
import io.lithe.web.ResponseContext;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ManagementEndpointsTest {

  private static final class FakeResponse implements ResponseContext {
    int status = 200;
    final Map<String, String> headers = new LinkedHashMap<>();
    final StringBuilder body = new StringBuilder();
    boolean committed;

    @Override
    public void status(int status) {
      this.status = status;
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
    public void text(String text) {
      committed = true;
      body.append(text);
    }

    @Override
    public void json(Object value) {
      committed = true;
      body.append(value);
    }

    @Override
    public void json(int status, Object value) {
      this.status = status;
      json(value);
    }

    @Override
    public void bytes(byte[] data) {
      committed = true;
      body.append(new String(data, StandardCharsets.UTF_8));
    }

    @Override
    public boolean isCommitted() {
      return committed;
    }

    @Override
    public void abort() {}
  }

  @Test
  void healthReflectsRuntimeState() throws Exception {
    InMemoryMetrics metrics = new InMemoryMetrics();
    RuntimeStatus down =
        new RuntimeStatus(ApplicationState.NEW, java.time.Instant.EPOCH, Duration.ZERO);
    ManagementEndpoints endpoints = ManagementEndpoints.builder(metrics, () -> down).build();
    FakeResponse downResponse = new FakeResponse();
    endpoints.health().handle(null, downResponse);
    assertEquals(503, downResponse.status);
    assertTrue(
        downResponse.body.toString().contains("\"status\":\"DOWN\""), downResponse.body.toString());

    RuntimeStatus up =
        new RuntimeStatus(
            ApplicationState.RUNNING, java.time.Instant.EPOCH, Duration.ofSeconds(42));
    ManagementEndpoints upEndpoints = ManagementEndpoints.builder(metrics, () -> up).build();
    FakeResponse upResponse = new FakeResponse();
    upEndpoints.health().handle(null, upResponse);
    assertEquals(200, upResponse.status);
    assertTrue(
        upResponse.body.toString().contains("\"status\":\"UP\""), upResponse.body.toString());
    assertTrue(
        upResponse.body.toString().contains("\"uptimeSeconds\":42"), upResponse.body.toString());
    assertEquals("application/json; charset=UTF-8", upResponse.headers.get("Content-Type"));
  }

  @Test
  void metricsAndPrometheusRenderRecordedRequests() throws Exception {
    InMemoryMetrics metrics = new InMemoryMetrics();
    metrics.recordRequest(io.lithe.common.HttpMethod.GET, 200, Duration.ofMillis(12));
    metrics.recordRequest(io.lithe.common.HttpMethod.POST, 404, Duration.ofMillis(3));
    RuntimeStatus up =
        new RuntimeStatus(ApplicationState.RUNNING, java.time.Instant.EPOCH, Duration.ZERO);
    ManagementEndpoints endpoints = ManagementEndpoints.builder(metrics, () -> up).build();

    assertEquals(3, endpoints.handlers().size());
    FakeResponse json = new FakeResponse();
    endpoints.metrics().handle(null, json);
    assertEquals(200, json.status);
    assertTrue(json.body.toString().contains("\"totalRequests\":2"), json.body.toString());
    assertTrue(json.body.toString().contains("\"200\":1"), json.body.toString());

    FakeResponse prom = new FakeResponse();
    endpoints.prometheus().handle(null, prom);
    assertEquals("text/plain; version=0.0.4; charset=UTF-8", prom.headers.get("Content-Type"));
    String text = prom.body.toString();
    assertTrue(text.contains("lithe_http_requests_total 2"), text);
    assertTrue(text.contains("lithe_http_requests_by_status_total{status=\"200\"} 1"), text);
    assertTrue(text.contains("lithe_http_requests_by_method_total{method=\"GET\"} 1"), text);
    assertTrue(text.contains("lithe_http_request_duration_seconds_max 0.012000"), text);
  }

  @Test
  void customPathsAndNullMetricsAreSupported() throws Exception {
    ManagementEndpoints endpoints =
        ManagementEndpoints.builder(null, null)
            .healthPath("status")
            .metricsPath(null)
            .prometheusPath("/export")
            .build();
    assertEquals(java.util.Set.of("/status", "/export"), endpoints.handlers().keySet());
    FakeResponse prom = new FakeResponse();
    endpoints.prometheus().handle(null, prom);
    assertTrue(prom.body.toString().contains("lithe_http_requests_total 0"), prom.body.toString());
  }
}
