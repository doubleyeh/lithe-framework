package io.lithe.observability;

import io.lithe.config.ConfigObject;
import io.lithe.config.ConfigProperty;
import java.time.Duration;
import java.util.Objects;

/** Immutable observability configuration. */
@ConfigObject(prefix = "lithe.observability")
public record ObservabilityConfig(
    @ConfigProperty(defaultValue = "true") boolean requestIdEnabled,
    @ConfigProperty(defaultValue = "X-Request-Id") String requestIdHeader,
    @ConfigProperty(defaultValue = "true") boolean logRequests,
    @ConfigProperty(defaultValue = "true") boolean logErrors,
    @ConfigProperty(defaultValue = "1s") Duration slowRequestThreshold,
    @ConfigProperty(defaultValue = "true") boolean metricsEnabled) {

  public ObservabilityConfig {
    Objects.requireNonNull(requestIdHeader, "requestIdHeader");
    if (requestIdHeader.isBlank()
        || requestIdHeader.indexOf('\r') >= 0
        || requestIdHeader.indexOf('\n') >= 0) {
      throw new IllegalArgumentException("requestIdHeader must be a valid non-blank header name");
    }
    Objects.requireNonNull(slowRequestThreshold, "slowRequestThreshold");
    if (slowRequestThreshold.isZero() || slowRequestThreshold.isNegative()) {
      throw new IllegalArgumentException("slowRequestThreshold must be greater than 0");
    }
  }

  public static ObservabilityConfig defaults() {
    return new ObservabilityConfig(true, "X-Request-Id", true, true, Duration.ofSeconds(1), true);
  }

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder {
    private boolean requestIdEnabled = true;
    private String requestIdHeader = "X-Request-Id";
    private boolean logRequests = true;
    private boolean logErrors = true;
    private Duration slowRequestThreshold = Duration.ofSeconds(1);
    private boolean metricsEnabled = true;

    private Builder() {}

    public Builder requestIdEnabled(boolean enabled) {
      this.requestIdEnabled = enabled;
      return this;
    }

    public Builder requestIdHeader(String header) {
      this.requestIdHeader = header;
      return this;
    }

    public Builder logRequests(boolean enabled) {
      this.logRequests = enabled;
      return this;
    }

    public Builder logErrors(boolean enabled) {
      this.logErrors = enabled;
      return this;
    }

    public Builder slowRequestThreshold(Duration threshold) {
      this.slowRequestThreshold = threshold;
      return this;
    }

    public Builder metricsEnabled(boolean enabled) {
      this.metricsEnabled = enabled;
      return this;
    }

    public ObservabilityConfig build() {
      return new ObservabilityConfig(
          requestIdEnabled,
          requestIdHeader,
          logRequests,
          logErrors,
          slowRequestThreshold,
          metricsEnabled);
    }
  }
}
