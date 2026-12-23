package io.lithe.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class SessionRateLimitTest {

  @Test
  void inMemorySessionRepositoryExpiresInvalidatesAndBoundsSessions() {
    MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    InMemorySessionRepository repository = new InMemorySessionRepository(2, clock);
    Session first = repository.create(Duration.ofMinutes(1));
    Session second = repository.create(Duration.ofMinutes(1));
    assertNotEquals(first.id(), second.id());
    assertTrue(repository.find(first.id()).isPresent());
    first.setAttribute("user", "alice");
    assertEquals("alice", first.getAttribute("user").orElseThrow());
    first.invalidate();
    assertTrue(repository.find(first.id()).isEmpty());

    clock.advance(Duration.ofMinutes(2));
    assertTrue(repository.find(second.id()).isEmpty());

    Session third = repository.create(Duration.ofMinutes(1));
    Session fourth = repository.create(Duration.ofMinutes(1));
    Session fifth = repository.create(Duration.ofMinutes(1));
    assertTrue(repository.size() <= 2);
    assertFalse(
        List.of(third, fourth, fifth).stream().allMatch(s -> repository.find(s.id()).isPresent())
            && repository.size() > 2);
  }

  @Test
  void fixedWindowRateLimiterLimitsPerKeyAndResetsWindow() throws Exception {
    FixedWindowRateLimiter limiter =
        new FixedWindowRateLimiter(new RateLimitConfig(2, Duration.ofMillis(80)));
    assertTrue(limiter.tryAcquire("client-a"));
    assertTrue(limiter.tryAcquire("client-a"));
    assertFalse(limiter.tryAcquire("client-a"));
    assertTrue(limiter.tryAcquire("client-b"));
    Thread.sleep(120);
    assertTrue(limiter.tryAcquire("client-a"));

    FixedWindowRateLimiter concurrent =
        new FixedWindowRateLimiter(new RateLimitConfig(3, Duration.ofMinutes(1)));
    int threads = 12;
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    try {
      CountDownLatch start = new CountDownLatch(1);
      AtomicInteger allowed = new AtomicInteger();
      List<Future<?>> futures = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        futures.add(
            executor.submit(
                () -> {
                  try {
                    start.await();
                  } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                  }
                  if (concurrent.tryAcquire("same-key")) {
                    allowed.incrementAndGet();
                  }
                }));
      }
      start.countDown();
      for (Future<?> future : futures) {
        future.get(5, TimeUnit.SECONDS);
      }
      assertEquals(3, allowed.get());
    } finally {
      executor.shutdownNow();
    }
  }

  private static final class MutableClock extends Clock {
    private Instant instant;

    private MutableClock(Instant instant) {
      this.instant = instant;
    }

    private void advance(Duration duration) {
      instant = instant.plus(duration);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return instant;
    }
  }
}
