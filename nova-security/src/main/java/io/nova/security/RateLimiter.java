package io.nova.security;

/** Rate limiter SPI. */
public interface RateLimiter {

  boolean tryAcquire(String key);
}
