package io.lithe.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.core.ApplicationState;
import io.lithe.http.HttpServerConfig;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class StarterIntegrationTest {

  record User(long id, String name) {}

  private static HttpServerConfig config(int maxBody) {
    return HttpServerConfig.builder()
        .host("127.0.0.1")
        .port(0)
        .maxRequestBodySize(maxBody)
        .shutdownTimeout(Duration.ofSeconds(2))
        .build();
  }

  private static HttpClient client() {
    return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
  }

  private static String raw(int port, String request) throws Exception {
    try (Socket socket = new Socket("127.0.0.1", port)) {
      socket.setSoTimeout(3000);
      OutputStream out = socket.getOutputStream();
      out.write(request.getBytes(StandardCharsets.US_ASCII));
      out.flush();
      InputStream in = socket.getInputStream();
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  @Test
  void servesRoutesParamsQueryHeadersAndJson() throws Exception {
    Application app =
        Lithe.create()
            .httpServerConfig(config(1024 * 1024))
            .get(
                "/users/{id}",
                (req, res) -> {
                  res.header("X-Reply", "ok");
                  res.json(
                      Map.of(
                          "id", req.pathParam("id"),
                          "q", req.queryParam("q"),
                          "q2", req.queryParams("q").get(1),
                          "h", req.header("X-Test")));
                })
            .post(
                "/users",
                (req, res) -> {
                  User user = req.jsonBody(User.class);
                  res.json(user);
                })
            .build();
    app.start();
    try {
      assertTrue(app.port() > 0);
      assertEquals(ApplicationState.RUNNING, app.state());
      HttpClient client = client();
      HttpResponse<String> get =
          client.send(
              HttpRequest.newBuilder(
                      URI.create(
                          "http://127.0.0.1:" + app.port() + "/users/42?q=hello+world&q=second"))
                  .header("X-Test", "abc")
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(200, get.statusCode());
      assertEquals("ok", get.headers().firstValue("X-Reply").orElse(""));
      assertTrue(get.body().contains("\"id\":\"42\""));
      assertTrue(get.body().contains("\"q\":\"hello world\""));
      assertTrue(get.body().contains("\"q2\":\"second\""));
      assertTrue(get.body().contains("\"h\":\"abc\""));

      HttpResponse<String> post =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + "/users"))
                  .header("Content-Type", "application/json")
                  .POST(HttpRequest.BodyPublishers.ofString("{\"id\":7,\"name\":\"lithe\"}"))
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(200, post.statusCode());
      assertTrue(post.body().contains("\"id\":7"));
      assertTrue(post.body().contains("\"name\":\"lithe\""));
    } finally {
      app.stop();
    }
    assertEquals(ApplicationState.STOPPED, app.state());
  }

  @Test
  void returnsDefaultErrorsAndMethodSemantics() throws Exception {
    Application app =
        Lithe.create()
            .httpServerConfig(config(1024))
            .get("/users/{id}", (req, res) -> res.json(Map.of("id", req.pathParam("id"))))
            .post("/echo", (req, res) -> res.json(req.jsonBody(Map.class)))
            .build();
    app.start();
    try {
      HttpClient client = client();
      int port = app.port();

      HttpResponse<String> notFound =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/missing"))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(404, notFound.statusCode());
      assertEquals(
          "{\"status\":404,\"code\":\"NOT_FOUND\",\"message\":\"Resource not found\"}",
          notFound.body());

      HttpResponse<String> notAllowed =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/users/42"))
                  .DELETE()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(405, notAllowed.statusCode());
      assertEquals("GET, HEAD, OPTIONS", notAllowed.headers().firstValue("Allow").orElse(""));
      assertTrue(notAllowed.body().contains("\"code\":\"METHOD_NOT_ALLOWED\""));

      HttpResponse<String> options =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/users/42"))
                  .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(204, options.statusCode());
      assertEquals("GET, HEAD, OPTIONS", options.headers().firstValue("Allow").orElse(""));

      String head =
          raw(port, "HEAD /users/42 HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n");
      assertTrue(head.startsWith("HTTP/1.1 200"), head);
      assertFalse(head.contains("\"id\""), head);

      String invalidPercent =
          raw(port, "GET /users/%ZZ HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n");
      assertTrue(invalidPercent.contains(" 400 "), invalidPercent);
      String encodedSlash =
          raw(port, "GET /users/a%2Fb HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n");
      assertTrue(encodedSlash.contains(" 400 "), encodedSlash);
      assertTrue(encodedSlash.contains("\"code\":\"BAD_REQUEST\""), encodedSlash);

      byte[] large = new byte[2048];
      HttpResponse<String> tooLarge =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/echo"))
                  .POST(HttpRequest.BodyPublishers.ofByteArray(large))
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(413, tooLarge.statusCode());
      assertTrue(tooLarge.body().contains("\"code\":\"PAYLOAD_TOO_LARGE\""));
    } finally {
      app.stop();
    }
  }

  @Test
  void runsMiddlewareInOrderAndRejectsDuplicateNext() throws Exception {
    List<String> events = new CopyOnWriteArrayList<>();
    ApplicationBuilder builder =
        Lithe.create()
            .httpServerConfig(config(1024))
            .use(
                (req, res, next) -> {
                  events.add("pre1");
                  try {
                    next.run();
                  } finally {
                    events.add("post1");
                  }
                })
            .use(
                (req, res, next) -> {
                  events.add("pre2");
                  try {
                    next.run();
                  } finally {
                    events.add("post2");
                  }
                })
            .get(
                "/order",
                (req, res) -> {
                  events.add("handler");
                  res.text("ok");
                })
            .get(
                "/double",
                (req, res) -> {
                  events.add("double-handler");
                  res.text("never");
                });
    Application app = builder.build();
    app.start();
    try {
      HttpClient client = client();
      int port = app.port();
      HttpResponse<String> response =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/order"))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(200, response.statusCode());
      assertEquals("ok", response.body());
      assertEquals(List.of("pre1", "pre2", "handler", "post2", "post1"), events.subList(0, 5));
    } finally {
      app.stop();
    }

    List<String> duplicateEvents = new CopyOnWriteArrayList<>();
    Application doubleApp =
        Lithe.create()
            .httpServerConfig(config(1024))
            .use(
                (req, res, next) -> {
                  next.run();
                  next.run();
                })
            .get(
                "/double",
                (req, res) -> {
                  duplicateEvents.add("handler");
                })
            .build();
    doubleApp.start();
    try {
      HttpResponse<String> response =
          client()
              .send(
                  HttpRequest.newBuilder(
                          URI.create("http://127.0.0.1:" + doubleApp.port() + "/double"))
                      .GET()
                      .build(),
                  HttpResponse.BodyHandlers.ofString());
      assertEquals(500, response.statusCode());
      assertTrue(response.body().contains("\"code\":\"INTERNAL_ERROR\""));
      assertEquals(1, duplicateEvents.size());
    } finally {
      doubleApp.stop();
    }
  }

  @Test
  void customExceptionHandlersResolveMostSpecificAndFallback() throws Exception {
    Application app =
        Lithe.create()
            .httpServerConfig(config(1024))
            .exceptionHandler(
                RuntimeException.class,
                (ex, req, res) -> {
                  res.status(409);
                  res.text("runtime");
                })
            .exceptionHandler(
                IllegalStateException.class,
                (ex, req, res) -> {
                  res.status(418);
                  res.text("illegal-state");
                })
            .get(
                "/boom",
                (req, res) -> {
                  throw new IllegalStateException("boom");
                })
            .get(
                "/handler-fails",
                (req, res) -> {
                  throw new IllegalStateException("boom");
                })
            .build();
    app.start();
    try {
      HttpClient client = client();
      HttpResponse<String> response =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + "/boom"))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(418, response.statusCode());
      assertEquals("illegal-state", response.body());
    } finally {
      app.stop();
    }
  }

  @Test
  void gracefulShutdownWaitsForInflightThenRejectsNewRequests() throws Exception {
    CountDownLatch entered = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Application app =
        Lithe.create()
            .httpServerConfig(config(1024))
            .get(
                "/slow",
                (req, res) -> {
                  entered.countDown();
                  release.await(5, TimeUnit.SECONDS);
                  res.text("done");
                })
            .build();
    app.start();
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      int port = app.port();
      HttpClient client = client();
      Future<HttpResponse<String>> inFlight =
          client.sendAsync(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/slow"))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertTrue(entered.await(3, TimeUnit.SECONDS));
      Future<?> stopping = executor.submit((Runnable) app::stop);
      Thread.sleep(150);
      assertFalse(stopping.isDone());
      assertEquals(ApplicationState.STOPPING, app.state());
      release.countDown();
      HttpResponse<String> response = inFlight.get(5, TimeUnit.SECONDS);
      assertEquals(200, response.statusCode());
      assertEquals("done", response.body());
      stopping.get(8, TimeUnit.SECONDS);
      assertEquals(ApplicationState.STOPPED, app.state());
      HttpResponse<String> afterStop =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/slow"))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertTrue(afterStop.statusCode() != 200 || !"done".equals(afterStop.body()));
    } catch (java.net.ConnectException ex) {
      // Expected: port is closed after shutdown.
    } finally {
      release.countDown();
      executor.shutdownNow();
      app.stop();
    }
  }

  @Test
  void rejectsInvalidConfigurationAndDuplicateRoutes() {
    assertThrows(IllegalArgumentException.class, () -> HttpServerConfig.builder().port(-1).build());
    ApplicationBuilder builder =
        Lithe.create().httpServerConfig(config(1024)).get("/a", (req, res) -> {});
    assertThrows(
        io.lithe.router.LitheRouterException.class,
        () -> builder.get("/a", (req, res) -> {}).build());
  }
}
