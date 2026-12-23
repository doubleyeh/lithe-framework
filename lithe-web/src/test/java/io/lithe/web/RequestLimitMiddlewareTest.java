package io.lithe.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.common.HttpMethod;
import io.lithe.http.HttpResponse;
import io.lithe.router.RouteDefinition;
import io.lithe.router.RouteTableBuilder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class RequestLimitMiddlewareTest {

  private static final class FakeResponse implements HttpResponse {
    int status = 200;
    final Map<String, String> headers = new LinkedHashMap<>();
    final StringBuilder body = new StringBuilder();
    boolean committed;

    @Override
    public void setStatus(int statusCode) {
      status = statusCode;
    }

    @Override
    public int status() {
      return status;
    }

    @Override
    public void setHeader(String name, String value) {
      headers.put(name, value);
    }

    @Override
    public void addHeader(String name, String value) {
      headers.put(name, value);
    }

    @Override
    public void write(byte[] data) {
      committed = true;
      body.append(new String(data, StandardCharsets.UTF_8));
    }

    @Override
    public void commit() {
      committed = true;
    }

    @Override
    public boolean isCommitted() {
      return committed;
    }

    @Override
    public void abort() {}
  }

  @Test
  void concurrencyLimitReleasesPermitsAndMapsTo429() throws Exception {
    CountDownLatch entered = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    AtomicReference<Throwable> overflow = new AtomicReference<>();
    AtomicReference<Throwable> afterRelease = new AtomicReference<>();

    try (RequestLimitMiddleware middleware =
        RequestLimitMiddleware.builder().maxConcurrentRequests(1).build()) {
      Thread holder =
          Thread.ofVirtual()
              .start(
                  () -> {
                    try {
                      middleware.apply(
                          null,
                          null,
                          () -> {
                            entered.countDown();
                            release.await(5, TimeUnit.SECONDS);
                          });
                    } catch (Throwable ex) {
                      afterRelease.set(ex);
                    }
                  });
      assertTrue(entered.await(3, TimeUnit.SECONDS));
      assertEquals(0, middleware.availablePermits());
      LitheWebException ex =
          assertThrows(
              LitheWebException.class,
              () ->
                  middleware.apply(
                      null, null, () -> overflow.set(new AssertionError("should not run"))));
      assertTrue(ex.reason() == LitheWebException.Reason.TOO_MANY_REQUESTS);
      release.countDown();
      holder.join(3000);
      assertEquals(1, middleware.availablePermits());
      middleware.apply(null, null, () -> {});
    }
    assertEquals(null, overflow.get());
    assertEquals(null, afterRelease.get());
  }

  @Test
  void timeoutCancelsDownstreamAndMapsTo504() throws Exception {
    CountDownLatch interrupted = new CountDownLatch(1);
    try (RequestLimitMiddleware middleware =
        RequestLimitMiddleware.builder().timeout(Duration.ofMillis(30)).build()) {
      WebApplication app =
          WebApplication.builder()
              .router(
                  new RouteTableBuilder()
                      .add(new RouteDefinition(HttpMethod.GET, "/slow", "slow"))
                      .build())
              .jsonCodec(new WebEdgeTest.DummyCodec())
              .middleware(middleware)
              .handler(
                  "slow",
                  (req, res) -> {
                    try {
                      Thread.sleep(5000);
                    } catch (InterruptedException ex) {
                      interrupted.countDown();
                      throw ex;
                    }
                  })
              .build();
      FakeResponse response = new FakeResponse();
      WebEdgeTest.FakeRequest request = new WebEdgeTest.FakeRequest();
      request.method = HttpMethod.GET;
      request.rawPath = "/slow";
      app.handle(request, response);
      assertEquals(504, response.status);
      assertTrue(response.body.toString().contains("REQUEST_TIMEOUT"), response.body.toString());
      assertTrue(interrupted.await(3, TimeUnit.SECONDS), "timed-out handler must be interrupted");
    }
  }

  @Test
  void builderRejectsInvalidConfiguration() {
    assertThrows(IllegalArgumentException.class, () -> RequestLimitMiddleware.builder().build());
    assertThrows(
        IllegalArgumentException.class,
        () -> RequestLimitMiddleware.builder().maxConcurrentRequests(-1));
    assertThrows(
        IllegalArgumentException.class,
        () -> RequestLimitMiddleware.builder().timeout(Duration.ZERO));
  }
}
