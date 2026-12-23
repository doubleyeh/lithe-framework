package io.lithe.security;

/** Rate limiter SPI. */
public interface RateLimiter {

  boolean tryAcquire(String key);
}
