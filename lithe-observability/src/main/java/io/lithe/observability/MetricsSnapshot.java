package io.lithe.observability;

import java.time.Duration;
import java.util.Map;

/** Immutable metrics snapshot. */
public record MetricsSnapshot(
    long totalRequests,
    Map<Integer, Long> statusCounts,
    Map<String, Long> methodCounts,
    Duration totalDuration,
    Duration maxDuration) {}
