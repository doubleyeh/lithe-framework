package io.lithe.observability;

import java.util.Map;
import java.util.Objects;

/** Formats a {@link MetricsSnapshot} as Prometheus text exposition format (0.0.4). */
public final class PrometheusMetricsFormatter {

  private PrometheusMetricsFormatter() {}

  /** Returns Prometheus text exposition for the given snapshot. */
  public static String format(MetricsSnapshot snapshot) {
    Objects.requireNonNull(snapshot, "snapshot");
    StringBuilder out = new StringBuilder();
    out.append("# HELP lithe_http_requests_total Total HTTP requests handled.\n")
        .append("# TYPE lithe_http_requests_total counter\n")
        .append("lithe_http_requests_total ")
        .append(snapshot.totalRequests())
        .append('\n');

    out.append("# HELP lithe_http_request_duration_seconds_total Sum of request durations.\n")
        .append("# TYPE lithe_http_request_duration_seconds_total counter\n")
        .append("lithe_http_request_duration_seconds_total ")
        .append(formatSeconds(snapshot.totalDuration()))
        .append('\n');

    out.append("# HELP lithe_http_request_duration_seconds_max Maximum request duration.\n")
        .append("# TYPE lithe_http_request_duration_seconds_max gauge\n")
        .append("lithe_http_request_duration_seconds_max ")
        .append(formatSeconds(snapshot.maxDuration()))
        .append('\n');

    out.append("# HELP lithe_http_requests_by_status_total Requests by HTTP status code.\n")
        .append("# TYPE lithe_http_requests_by_status_total counter\n");
    for (Map.Entry<Integer, Long> entry : snapshot.statusCounts().entrySet()) {
      out.append("lithe_http_requests_by_status_total{status=\"")
          .append(entry.getKey())
          .append("\"} ")
          .append(entry.getValue())
          .append('\n');
    }

    out.append("# HELP lithe_http_requests_by_method_total Requests by HTTP method.\n")
        .append("# TYPE lithe_http_requests_by_method_total counter\n");
    for (Map.Entry<String, Long> entry : snapshot.methodCounts().entrySet()) {
      out.append("lithe_http_requests_by_method_total{method=\"")
          .append(sanitizeLabel(entry.getKey()))
          .append("\"} ")
          .append(entry.getValue())
          .append('\n');
    }
    return out.toString();
  }

  private static String formatSeconds(java.time.Duration duration) {
    long nanos = duration == null ? 0L : duration.toNanos();
    return String.format(java.util.Locale.ROOT, "%.6f", nanos / 1_000_000_000.0);
  }

  private static String sanitizeLabel(String value) {
    StringBuilder out = new StringBuilder(value.length());
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (ch == '\\' || ch == '"' || ch == '\n') {
        out.append('\\');
        out.append(ch == '\n' ? 'n' : ch);
      } else {
        out.append(ch);
      }
    }
    return out.toString();
  }
}
