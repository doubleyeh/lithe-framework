package io.lithe.http.jdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.http.HttpHandler;
import io.lithe.http.HttpServer;
import io.lithe.http.HttpServerConfig;
import io.lithe.http.HttpServerState;
import io.lithe.http.LitheHttpException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class JdkHttpServerProviderTest {

  private static HttpServerConfig config(int maxBody) {
    return HttpServerConfig.builder()
        .host("127.0.0.1")
        .port(0)
        .maxRequestBodySize(maxBody)
        .shutdownTimeout(Duration.ofSeconds(1))
        .build();
  }

  @Test
  void servesRealRequestsOnEphemeralPortAndStopsCleanly() throws Exception {
    HttpHandler handler =
        (request, response) -> {
          response.setHeader("Content-Type", "text/plain; charset=UTF-8");
          response.write("ok".getBytes(StandardCharsets.UTF_8));
        };
    HttpServer server = new JdkHttpServerProvider().create(config(1024), handler);
    server.start();
    try {
      assertTrue(server.port() > 0);
      assertEquals(HttpServerState.RUNNING, server.state());
      HttpResponse<String> response =
          HttpClient.newHttpClient()
              .send(
                  java.net.http.HttpRequest.newBuilder(
                          URI.create("http://127.0.0.1:" + server.port() + "/any"))
                      .GET()
                      .build(),
                  HttpResponse.BodyHandlers.ofString());
      assertEquals(200, response.statusCode());
      assertEquals("ok", response.body());
      server.stopAccepting();
      assertEquals(HttpServerState.STOPPING, server.state());
      assertTrue(server.awaitDrained(Duration.ofSeconds(2)));
      server.close();
      assertEquals(HttpServerState.STOPPED, server.state());
      server.close();
    } finally {
      server.abort();
    }
  }

  @Test
  void bodyLimitThrowsPayloadTooLarge() throws Exception {
    AtomicReference<LitheHttpException> failure = new AtomicReference<>();
    HttpHandler handler =
        (request, response) -> {
          try {
            request.body().readAllBytes();
          } catch (LitheHttpException ex) {
            failure.set(ex);
            throw ex;
          }
        };
    HttpServer server = new JdkHttpServerProvider().create(config(4), handler);
    server.start();
    try {
      IOException clientFailure =
          assertThrows(
              IOException.class,
              () ->
                  HttpClient.newHttpClient()
                      .send(
                          java.net.http.HttpRequest.newBuilder(
                                  URI.create("http://127.0.0.1:" + server.port() + "/"))
                              .POST(
                                  java.net.http.HttpRequest.BodyPublishers.ofByteArray(
                                      new byte[32]))
                              .build(),
                          HttpResponse.BodyHandlers.ofString()));
      Objects.requireNonNull(clientFailure);
    } catch (Exception ex) {
      throw ex;
    } finally {
      server.abort();
    }
    assertEquals(LitheHttpException.Reason.PAYLOAD_TOO_LARGE, failure.get().reason());
  }

  private static final class Objects {
    static void requireNonNull(Object value) {
      if (value == null) {
        throw new AssertionError("expected non-null");
      }
    }
  }
}
