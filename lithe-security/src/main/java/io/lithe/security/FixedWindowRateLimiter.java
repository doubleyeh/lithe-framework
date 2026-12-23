package io.lithe.security;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** Per-key fixed-window rate limiter with bounded key cardinality. */
public final class FixedWindowRateLimiter implements RateLimiter {

  private static final int DEFAULT_MAX_KEYS = 100_000;

  private final RateLimitConfig config;
  private final long windowNanos;
  private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
  private final int maxKeys;

  public FixedWindowRateLimiter(RateLimitConfig config) {
    this(config, DEFAULT_MAX_KEYS);
  }

  public FixedWindowRateLimiter(RateLimitConfig config, int maxKeys) {
    this.config = Objects.requireNonNull(config, "config");
    if (maxKeys <= 0) {
      throw new IllegalArgumentException("maxKeys must be greater than 0");
    }
    this.windowNanos = config.window().toNanos();
    this.maxKeys = maxKeys;
  }

  @Override
  public boolean tryAcquire(String key) {
    Objects.requireNonNull(key, "key");
    long now = System.nanoTime();
    if (buckets.size() >= maxKeys && !buckets.containsKey(key)) {
      evictExpired(now);
    }
    Bucket bucket = buckets.computeIfAbsent(key, unused -> new Bucket(now));
    return bucket.tryAcquire(now, config.maxRequests(), windowNanos);
  }

  private void evictExpired(long now) {
    var iterator = buckets.entrySet().iterator();
    while (iterator.hasNext()) {
      Bucket bucket = iterator.next().getValue();
      if (bucket.isExpired(now, windowNanos)) {
        iterator.remove();
      }
    }
  }

  private static final class Bucket {
    private long windowStart;
    private int count;

    private Bucket(long now) {
      this.windowStart = now;
    }

    private synchronized boolean tryAcquire(long now, int maxRequests, long windowNanos) {
      if (now - windowStart >= windowNanos) {
        windowStart = now;
        count = 0;
      }
      if (count < maxRequests) {
        count++;
        return true;
      }
      return false;
    }

    private synchronized boolean isExpired(long now, long windowNanos) {
      return now - windowStart >= windowNanos;
    }
  }
}
