package io.lithe.security;

import io.lithe.web.Middleware;
import io.lithe.web.Next;
import io.lithe.web.RequestContext;
import io.lithe.web.ResponseContext;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/** Fixed-window rate limiting middleware keyed by client remote address or custom resolver. */
public final class RateLimitMiddleware implements Middleware {

  private final RateLimitConfig config;
  private final RateLimiter limiter;
  private final Function<RequestContext, String> keyResolver;

  private RateLimitMiddleware(Builder builder) {
    this.config = builder.config;
    this.limiter = builder.limiter == null ? new FixedWindowRateLimiter(config) : builder.limiter;
    this.keyResolver =
        builder.keyResolver == null
            ? request -> {
              String remote = request.remoteAddress();
              return remote == null || remote.isBlank() ? "unknown" : remote;
            }
            : builder.keyResolver;
  }

  public static Builder builder(RateLimitConfig config) {
    return new Builder(config);
  }

  @Override
  public void apply(RequestContext request, ResponseContext response, Next next) throws Exception {
    String key = keyResolver.apply(request);
    if (!limiter.tryAcquire(key == null ? "unknown" : key)) {
      if (response.isCommitted()) {
        response.abort();
        return;
      }
      long seconds = Math.max(1L, (config.window().toMillis() + 999) / 1000);
      response.header("Retry-After", Long.toString(seconds));
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("status", 429);
      body.put("code", "RATE_LIMITED");
      body.put("message", "Too many requests");
      response.json(429, body);
      return;
    }
    next.run();
  }

  /** Builder for {@link RateLimitMiddleware}. */
  public static final class Builder {
    private final RateLimitConfig config;
    private RateLimiter limiter;
    private Function<RequestContext, String> keyResolver;

    private Builder(RateLimitConfig config) {
      this.config = Objects.requireNonNull(config, "config");
    }

    public Builder limiter(RateLimiter limiter) {
      this.limiter = Objects.requireNonNull(limiter, "limiter");
      return this;
    }

    public Builder keyResolver(Function<RequestContext, String> keyResolver) {
      this.keyResolver = Objects.requireNonNull(keyResolver, "keyResolver");
      return this;
    }

    public RateLimitMiddleware build() {
      return new RateLimitMiddleware(this);
    }
  }
}
