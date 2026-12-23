package io.lithe.http.jdk;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.http.HttpHandler;
import io.lithe.http.HttpServer;
import io.lithe.http.HttpServerConfig;
import io.lithe.http.HttpServerState;
import io.lithe.http.LitheHttpException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class JdkHttpServerEdgeTest {

  private static HttpServerConfig cfg(int port) {
    return HttpServerConfig.builder()
        .host("127.0.0.1")
        .port(port)
        .shutdownTimeout(Duration.ofMillis(100))
        .build();
  }

  @Test
  void startFailureSetsFailedStateAndCloseCleansUp() throws Exception {
    HttpServer first =
        new JdkHttpServerProvider().create(cfg(0), (req, res) -> res.write("ok".getBytes()));
    first.start();
    try {
      int busyPort = first.port();
      HttpServer second =
          new JdkHttpServerProvider()
              .create(cfg(busyPort), (req, res) -> res.write("ok".getBytes()));
      LitheHttpException ex = assertThrows(LitheHttpException.class, second::start);
      assertEquals(LitheHttpException.Reason.START_FAILED, ex.reason());
      assertEquals(HttpServerState.FAILED, second.state());
      assertThrows(IllegalStateException.class, second::port);
      second.close();
      assertEquals(HttpServerState.STOPPED, second.state());
      second.abort();
      assertEquals(HttpServerState.STOPPED, second.state());
    } finally {
      first.abort();
    }
  }

  @Test
  void awaitDrainedTimesOutAndHandlesInterruptionAndAbortWithActiveExchange() throws Exception {
    CountDownLatch entered = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    HttpHandler handler =
        (req, res) -> {
          entered.countDown();
          try {
            release.await(5, TimeUnit.SECONDS);
          } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
          }
          res.write("done".getBytes());
        };
    HttpServer server = new JdkHttpServerProvider().create(cfg(0), handler);
    server.start();
    try {
      int port = server.port();
      HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
      AtomicReference<Object> result = new AtomicReference<>();
      Thread caller =
          new Thread(
              () -> {
                try {
                  result.set(
                      client.send(
                          HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/slow"))
                              .GET()
                              .build(),
                          HttpResponse.BodyHandlers.ofString()));
                } catch (Exception ex) {
                  result.set(ex);
                }
              });
      caller.start();
      assertTrue(entered.await(3, TimeUnit.SECONDS));
      assertFalse(server.awaitDrained(Duration.ZERO));

      AtomicReference<Boolean> interruptedResult = new AtomicReference<>();
      Thread drainer =
          new Thread(
              () -> {
                interruptedResult.set(server.awaitDrained(Duration.ofSeconds(5)));
              });
      drainer.start();
      Thread.sleep(50);
      drainer.interrupt();
      drainer.join(2000);
      assertFalse(interruptedResult.get());

      // abort with an active exchange closes it
      server.abort();
      assertEquals(HttpServerState.STOPPED, server.state());
      release.countDown();
      caller.join(3000);
      assertTrue(server.awaitDrained(Duration.ofSeconds(1)));
    } finally {
      release.countDown();
      server.abort();
    }
  }
}
