package io.nova.observability;

import io.nova.core.ApplicationState;
import java.time.Duration;
import java.time.Instant;

/** Immutable snapshot of application runtime state. */
public record RuntimeStatus(ApplicationState state, Instant changedAt, Duration uptime) {}
