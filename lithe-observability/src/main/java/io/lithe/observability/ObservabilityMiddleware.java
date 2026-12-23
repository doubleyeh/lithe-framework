package io.lithe.observability;

import io.lithe.observability.logging.LitheLogger;
import io.lithe.observability.logging.LitheLoggerFactory;
import io.lithe.web.Middleware;
import io.lithe.web.Next;
import io.lithe.web.RequestContext;
import io.lithe.web.ResponseContext;
import java.time.Duration;
import java.util.Objects;

/** Request correlation id, structured request/slow/error logging and metrics middleware. */
public final class ObservabilityMiddleware implements Middleware {

  private final ObservabilityConfig config;
  private final LitheLogger logger;
  private final MetricsRecorder metrics;

  private ObservabilityMiddleware(Builder builder) {
    this.config = builder.config;
    this.logger = builder.logger;
    this.metrics = builder.metrics;
  }

  public static Builder builder(ObservabilityConfig config, LitheLoggerFactory loggerFactory) {
    return new Builder(config, loggerFactory);
  }

  @Override
  public void apply(RequestContext request, ResponseContext response, Next next) throws Exception {
    String requestId = null;
    if (config.requestIdEnabled()) {
      String incoming = request.header(config.requestIdHeader());
      requestId = RequestIds.resolveIncoming(incoming);
      ObservabilityContextHolder.setRequestId(requestId);
      response.header(config.requestIdHeader(), requestId);
    }
    long startNanos = System.nanoTime();
    Throwable failure = null;
    try {
      next.run();
    } catch (Exception ex) {
      failure = ex;
      if (config.logErrors()) {
        logger.error(
            "request failed" + fields(request, requestId, response.status(), elapsed(startNanos)),
            ex);
      }
      throw ex;
    } catch (Error error) {
      failure = error;
      if (config.logErrors()) {
        logger.error(
            "request failed" + fields(request, requestId, response.status(), elapsed(startNanos)),
            error);
      }
      throw error;
    } finally {
      Duration duration = elapsed(startNanos);
      int status = failure != null ? 500 : response.status();
      if (failure == null && config.logRequests()) {
        String message = "request completed" + fields(request, requestId, status, duration);
        if (duration.compareTo(config.slowRequestThreshold()) >= 0) {
          logger.warn("slow " + message);
        } else {
          logger.info(message);
        }
      }
      if (metrics != null && config.metricsEnabled()) {
        metrics.recordRequest(request.method(), status, duration);
      }
      ObservabilityContextHolder.clear();
    }
  }

  private static String fields(
      RequestContext request, String requestId, int status, Duration duration) {
    StringBuilder builder = new StringBuilder();
    builder.append(" method=").append(request.method());
    builder.append(" path=").append(sanitize(request.path()));
    builder.append(" status=").append(status);
    builder.append(" durationMs=").append(duration.toMillis());
    if (requestId != null) {
      builder.append(" requestId=").append(requestId);
    }
    return builder.toString();
  }

  private static Duration elapsed(long startNanos) {
    return Duration.ofNanos(Math.max(0L, System.nanoTime() - startNanos));
  }

  private static String sanitize(String value) {
    if (value == null) {
      return "";
    }
    StringBuilder builder = new StringBuilder(value.length());
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (ch == '\r' || ch == '\n' || ch < 0x20 || ch == 0x7f) {
        builder.append('?');
      } else {
        builder.append(ch);
      }
    }
    return builder.toString();
  }

  /** Builder for {@link ObservabilityMiddleware}. */
  public static final class Builder {
    private final ObservabilityConfig config;
    private final LitheLogger logger;
    private MetricsRecorder metrics;

    private Builder(ObservabilityConfig config, LitheLoggerFactory loggerFactory) {
      this.config = Objects.requireNonNull(config, "config");
      Objects.requireNonNull(loggerFactory, "loggerFactory");
      this.logger = loggerFactory.getLogger(ObservabilityMiddleware.class.getName());
    }

    public Builder metrics(MetricsRecorder metrics) {
      this.metrics = Objects.requireNonNull(metrics, "metrics");
      return this;
    }

    public ObservabilityMiddleware build() {
      return new ObservabilityMiddleware(this);
    }
  }
}
