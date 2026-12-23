package io.lithe.http;

import java.time.Duration;
import java.util.Objects;

/** Immutable HTTP runtime configuration. Phase 1 reads no external configuration sources. */
public final class HttpServerConfig {

  public static final String DEFAULT_HOST = "0.0.0.0";
  public static final int DEFAULT_PORT = 8080;
  public static final long DEFAULT_MAX_REQUEST_BODY_SIZE = 1024L * 1024L;
  public static final Duration DEFAULT_SHUTDOWN_TIMEOUT = Duration.ofSeconds(30);

  private final String host;
  private final int port;
  private final long maxRequestBodySize;
  private final Duration shutdownTimeout;

  private HttpServerConfig(Builder builder) {
    this.host = builder.host;
    this.port = builder.port;
    this.maxRequestBodySize = builder.maxRequestBodySize;
    this.shutdownTimeout = builder.shutdownTimeout;
  }

  public static Builder builder() {
    return new Builder();
  }

  public String host() {
    return host;
  }

  public int port() {
    return port;
  }

  public long maxRequestBodySize() {
    return maxRequestBodySize;
  }

  public Duration shutdownTimeout() {
    return shutdownTimeout;
  }

  /** Builder for {@link HttpServerConfig}. */
  public static final class Builder {
    private String host = DEFAULT_HOST;
    private int port = DEFAULT_PORT;
    private long maxRequestBodySize = DEFAULT_MAX_REQUEST_BODY_SIZE;
    private Duration shutdownTimeout = DEFAULT_SHUTDOWN_TIMEOUT;

    private Builder() {}

    public Builder host(String host) {
      this.host = Objects.requireNonNull(host, "host");
      return this;
    }

    public Builder port(int port) {
      this.port = port;
      return this;
    }

    public Builder maxRequestBodySize(long maxRequestBodySize) {
      this.maxRequestBodySize = maxRequestBodySize;
      return this;
    }

    public Builder shutdownTimeout(Duration shutdownTimeout) {
      this.shutdownTimeout = Objects.requireNonNull(shutdownTimeout, "shutdownTimeout");
      return this;
    }

    public HttpServerConfig build() {
      if (host.isBlank()) {
        throw new IllegalArgumentException("host must not be blank");
      }
      if (port < 0 || port > 65535) {
        throw new IllegalArgumentException("port must be between 0 and 65535");
      }
      if (maxRequestBodySize <= 0) {
        throw new IllegalArgumentException("maxRequestBodySize must be greater than 0");
      }
      if (shutdownTimeout.isZero() || shutdownTimeout.isNegative()) {
        throw new IllegalArgumentException("shutdownTimeout must be greater than 0");
      }
      return new HttpServerConfig(this);
    }
  }
}
