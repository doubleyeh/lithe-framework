# LITHE Phase 6 — Observability API Contract

Status: Implemented and verified.

## Module

`lithe-observability` depends on `lithe-common`, `lithe-config`, `lithe-web`, `lithe-core`.
ArchUnit verifies it does not depend on DI, router, HTTP API, JSON, security, JDBC, transaction, starter, Jackson, Netty, SnakeYAML or SLF4J.

## Logging SPI (`io.lithe.observability.logging`)

- `LitheLogger`: debug/info/warn/error with optional Throwable; no concrete logging framework in API.
- `LitheLoggerFactory`: `getLogger(String name)`.
- `JdkLoggerFactory`: java.util.logging adapter (no external dependency).
- `NopLoggerFactory`: no-op factory for tests/embedded use.

## Configuration

`ObservabilityConfig` (`@ConfigObject(prefix = "lithe.observability")`):
- `requestIdEnabled` default true
- `requestIdHeader` default `X-Request-Id`
- `logRequests` default true
- `logErrors` default true
- `slowRequestThreshold` default 1s
- `metricsEnabled` default true

## Request correlation and middleware

- `RequestIds`: validates `[A-Za-z0-9._-]{1,128}`; accepts valid incoming id, otherwise generates UUID.
- `ObservabilityContextHolder`: thread-local request id, cleared in `finally`.
- `ObservabilityMiddleware`:
  - resolves/propagates request id header
  - logs structured request completion: method, sanitized path (no query/headers/body), status, durationMs, requestId
  - logs WARN for requests at/above slow threshold
  - logs ERROR with exception for failed requests and rethrows for normal Web exception handling
  - records metrics when enabled
  - sanitizes control characters and never logs query strings/headers/body

## Metrics

- `MetricsRecorder`: `recordRequest(HttpMethod, int status, Duration)`, `snapshot()`.
- `MetricsSnapshot`: totalRequests, statusCounts, methodCounts, totalDuration, maxDuration.
- `InMemoryMetrics`: thread-safe bounded in-process recorder with `reset()`.

## Runtime status and lifecycle logging

- `RuntimeStatus`: state, changedAt, uptime.
- `RuntimeStatusTracker implements LifecycleParticipant`:
  - logs state transitions at INFO, FAILED at ERROR
  - exposes current status snapshot and uptime
