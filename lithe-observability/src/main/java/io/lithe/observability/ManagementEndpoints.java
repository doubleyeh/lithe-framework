package io.lithe.observability;

import io.lithe.core.ApplicationState;
import io.lithe.web.Handler;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Ready-to-register HTTP management endpoints for health checks and metrics.
 *
 * <p>Default paths: {@code /health} (JSON), {@code /metrics} (JSON), {@code /metrics/prometheus}
 * (Prometheus text). Register with the application builder via {@code
 * endpoints.handlers().forEach(app::get)}.
 */
public final class ManagementEndpoints {

  private final Supplier<RuntimeStatus> status;
  private final MetricsRecorder metrics;
  private final String healthPath;
  private final String metricsPath;
  private final String prometheusPath;

  private ManagementEndpoints(Builder builder) {
    this.status = builder.status;
    this.metrics = builder.metrics;
    this.healthPath = builder.healthPath;
    this.metricsPath = builder.metricsPath;
    this.prometheusPath = builder.prometheusPath;
  }

  public static Builder builder(MetricsRecorder metrics, Supplier<RuntimeStatus> status) {
    return new Builder(metrics, status);
  }

  /** Returns the path -> handler map for all enabled endpoints. */
  public Map<String, Handler> handlers() {
    Map<String, Handler> result = new LinkedHashMap<>();
    if (healthPath != null) result.put(healthPath, health());
    if (metricsPath != null) result.put(metricsPath, metrics());
    if (prometheusPath != null) result.put(prometheusPath, prometheus());
    return result;
  }

  /** Health endpoint: 200 UP when running, 503 DOWN otherwise. */
  public Handler health() {
    return (request, response) -> {
      RuntimeStatus current = status == null ? null : status.get();
      boolean up = current != null && current.state() == ApplicationState.RUNNING;
      response.status(up ? 200 : 503);
      response.header("Content-Type", "application/json; charset=UTF-8");
      response.header("Cache-Control", "no-store");
      StringBuilder json =
          new StringBuilder("{\"status\":\"").append(up ? "UP" : "DOWN").append('"');
      if (current != null) {
        json.append(",\"state\":\"")
            .append(current.state().name())
            .append('"')
            .append(",\"uptimeSeconds\":")
            .append(current.uptime().getSeconds());
      }
      response.text(json.append('}').toString());
    };
  }

  /** JSON metrics endpoint. */
  public Handler metrics() {
    return (request, response) -> {
      MetricsSnapshot snapshot = snapshot();
      response.status(200);
      response.header("Content-Type", "application/json; charset=UTF-8");
      response.header("Cache-Control", "no-store");
      response.text(toJson(snapshot));
    };
  }

  /** Prometheus text exposition endpoint. */
  public Handler prometheus() {
    return (request, response) -> {
      response.status(200);
      response.header("Content-Type", "text/plain; version=0.0.4; charset=UTF-8");
      response.header("Cache-Control", "no-store");
      response.bytes(
          PrometheusMetricsFormatter.format(snapshot()).getBytes(StandardCharsets.UTF_8));
    };
  }

  private MetricsSnapshot snapshot() {
    return metrics == null
        ? new MetricsSnapshot(
            0, Map.of(), Map.of(), java.time.Duration.ZERO, java.time.Duration.ZERO)
        : metrics.snapshot();
  }

  private static String toJson(MetricsSnapshot snapshot) {
    StringBuilder json =
        new StringBuilder("{\"totalRequests\":")
            .append(snapshot.totalRequests())
            .append(",\"totalDurationMillis\":")
            .append(snapshot.totalDuration().toMillis())
            .append(",\"maxDurationMillis\":")
            .append(snapshot.maxDuration().toMillis())
            .append(",\"statusCounts\":{");
    appendMap(json, snapshot.statusCounts());
    json.append("},\"methodCounts\":{");
    appendMapString(json, snapshot.methodCounts());
    return json.append("}}").toString();
  }

  private static void appendMap(StringBuilder json, Map<Integer, Long> values) {
    boolean first = true;
    for (Map.Entry<Integer, Long> entry : values.entrySet()) {
      if (!first) json.append(',');
      first = false;
      json.append('"').append(entry.getKey()).append("\":").append(entry.getValue());
    }
  }

  private static void appendMapString(StringBuilder json, Map<String, Long> values) {
    boolean first = true;
    for (Map.Entry<String, Long> entry : values.entrySet()) {
      if (!first) json.append(',');
      first = false;
      json.append('"').append(escape(entry.getKey())).append("\":").append(entry.getValue());
    }
  }

  private static String escape(String value) {
    return value.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  /** Builder for {@link ManagementEndpoints}. */
  public static final class Builder {
    private final MetricsRecorder metrics;
    private final Supplier<RuntimeStatus> status;
    private String healthPath = "/health";
    private String metricsPath = "/metrics";
    private String prometheusPath = "/metrics/prometheus";

    private Builder(MetricsRecorder metrics, Supplier<RuntimeStatus> status) {
      this.metrics = metrics;
      this.status = status;
    }

    public Builder healthPath(String path) {
      this.healthPath = normalize(path);
      return this;
    }

    public Builder metricsPath(String path) {
      this.metricsPath = normalize(path);
      return this;
    }

    public Builder prometheusPath(String path) {
      this.prometheusPath = normalize(path);
      return this;
    }

    private static String normalize(String path) {
      if (path == null || path.isBlank()) return null;
      Objects.requireNonNull(path, "path");
      return path.startsWith("/") ? path : "/" + path;
    }

    public ManagementEndpoints build() {
      return new ManagementEndpoints(this);
    }
  }
}
