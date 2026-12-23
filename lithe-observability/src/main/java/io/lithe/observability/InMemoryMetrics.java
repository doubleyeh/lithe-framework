package io.lithe.observability;

import io.lithe.common.HttpMethod;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Thread-safe in-memory request metrics recorder. */
public final class InMemoryMetrics implements MetricsRecorder {

  private long totalRequests;
  private long totalDurationNanos;
  private long maxDurationNanos;
  private final Map<Integer, Long> statusCounts = new LinkedHashMap<>();
  private final Map<String, Long> methodCounts = new LinkedHashMap<>();

  @Override
  public synchronized void recordRequest(HttpMethod method, int status, Duration duration) {
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(duration, "duration");
    totalRequests++;
    long nanos = Math.max(0L, duration.toNanos());
    totalDurationNanos += nanos;
    maxDurationNanos = Math.max(maxDurationNanos, nanos);
    statusCounts.merge(status, 1L, Long::sum);
    methodCounts.merge(method.value(), 1L, Long::sum);
  }

  @Override
  public synchronized MetricsSnapshot snapshot() {
    return new MetricsSnapshot(
        totalRequests,
        Map.copyOf(statusCounts),
        Map.copyOf(methodCounts),
        Duration.ofNanos(totalDurationNanos),
        Duration.ofNanos(maxDurationNanos));
  }

  public synchronized void reset() {
    totalRequests = 0;
    totalDurationNanos = 0;
    maxDurationNanos = 0;
    statusCounts.clear();
    methodCounts.clear();
  }
}
