package io.lithe.observability;

import io.lithe.common.HttpMethod;
import java.time.Duration;

/** Minimal metrics recording SPI for request counts, statuses and durations. */
public interface MetricsRecorder {

  void recordRequest(HttpMethod method, int status, Duration duration);

  MetricsSnapshot snapshot();
}
