package io.lithe.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.http.HttpServerConfig;
import io.lithe.security.Authenticator;
import io.lithe.security.AuthorizationPolicy;
import io.lithe.security.Principal;
import io.lithe.security.SecurityConfig;
import io.lithe.security.SecurityContextHolder;
import io.lithe.security.SecurityMiddleware;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class StarterSecurityIntegrationTest {

  private static HttpServerConfig config() {
    return HttpServerConfig.builder()
        .host("127.0.0.1")
        .port(0)
        .shutdownTimeout(Duration.ofSeconds(2))
        .build();
  }

  private static HttpClient client() {
    return HttpClient.newHttpClient();
  }

  @Test
  void appliesSecurityHeadersAuthenticationAuthorizationCorsAndCsrf() throws Exception {
    SecurityConfig securityConfig =
        SecurityConfig.builder()
            .corsAllowedOrigins("https://example.com")
            .corsAllowCredentials(true)
            .csrfEnabled(true)
            .build();
    Authenticator authenticator =
        request ->
            Optional.ofNullable(request.header("X-User"))
                .map(
                    name ->
                        new Principal(
                            name, name.equals("admin") ? Set.of("ADMIN") : Set.of("USER")));
    AuthorizationPolicy policy =
        (httpSecurityContext, request) -> {
          String path = request.path();
          if (path.startsWith("/public")) {
            return true;
          }
          if (path.equals("/admin")) {
            return httpSecurityContext.hasAuthority("ADMIN");
          }
          return httpSecurityContext.isAuthenticated();
        };
    Application app =
        Lithe.create()
            .httpServerConfig(config())
            .use(
                SecurityMiddleware.builder(securityConfig)
                    .authenticator(authenticator)
                    .authorization(policy)
                    .build())
            .get(
                "/secure",
                (req, res) ->
                    res.json(
                        Map.of(
                            "user", SecurityContextHolder.current().name(),
                            "auth", SecurityContextHolder.current().isAuthenticated())))
            .get("/admin", (req, res) -> res.text("admin"))
            .get(
                "/whoami",
                (req, res) -> {
                  try {
                    Thread.sleep(10);
                  } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                  }
                  res.text(SecurityContextHolder.current().name());
                })
            .get("/public/hello", (req, res) -> res.text("public"))
            .post("/submit", (req, res) -> res.text("ok"))
            .build();
    app.start();
    try {
      int port = app.port();
      HttpClient client = client();

      HttpResponse<String> unauthenticated =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/secure"))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(401, unauthenticated.statusCode());
      assertTrue(unauthenticated.body().contains("\"code\":\"UNAUTHORIZED\""));
      assertEquals(
          "nosniff", unauthenticated.headers().firstValue("X-Content-Type-Options").orElse(""));
      assertEquals("DENY", unauthenticated.headers().firstValue("X-Frame-Options").orElse(""));
      assertEquals(
          "no-referrer", unauthenticated.headers().firstValue("Referrer-Policy").orElse(""));

      HttpResponse<String> secured =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/secure"))
                  .header("X-User", "alice")
                  .header("Origin", "https://example.com")
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(200, secured.statusCode());
      assertTrue(secured.body().contains("\"user\":\"alice\""));
      assertTrue(secured.body().contains("\"auth\":true"));
      assertEquals(
          "https://example.com",
          secured.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
      assertEquals(
          "true", secured.headers().firstValue("Access-Control-Allow-Credentials").orElse(""));
      assertEquals("Origin", secured.headers().firstValue("Vary").orElse(""));

      HttpResponse<String> forbidden =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/admin"))
                  .header("X-User", "alice")
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(403, forbidden.statusCode());
      assertTrue(forbidden.body().contains("\"code\":\"FORBIDDEN\""));

      HttpResponse<String> admin =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/admin"))
                  .header("X-User", "admin")
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(200, admin.statusCode());
      assertEquals("admin", admin.body());

      HttpResponse<String> notFound =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/missing"))
                  .header("X-User", "alice")
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(404, notFound.statusCode());
      assertEquals("nosniff", notFound.headers().firstValue("X-Content-Type-Options").orElse(""));

      HttpResponse<String> publicNoAuth =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/public/hello"))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(200, publicNoAuth.statusCode());
      assertEquals("public", publicNoAuth.body());

      HttpResponse<String> preflight =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/secure"))
                  .header("Origin", "https://example.com")
                  .header("Access-Control-Request-Method", "GET")
                  .header("Access-Control-Request-Headers", "X-User")
                  .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(204, preflight.statusCode());
      assertEquals(
          "https://example.com",
          preflight.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
      assertTrue(
          preflight
              .headers()
              .firstValue("Access-Control-Allow-Methods")
              .orElse("")
              .contains("GET"));
      assertEquals(
          "X-User", preflight.headers().firstValue("Access-Control-Allow-Headers").orElse(""));

      HttpResponse<String> badOrigin =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/secure"))
                  .header("Origin", "https://evil.example")
                  .header("Access-Control-Request-Method", "GET")
                  .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(403, badOrigin.statusCode());

      HttpResponse<String> validCsrf =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/submit"))
                  .header("X-User", "alice")
                  .header("Cookie", "XSRF-TOKEN=token123")
                  .header("X-CSRF-Token", "token123")
                  .POST(HttpRequest.BodyPublishers.noBody())
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(200, validCsrf.statusCode());
      assertEquals("ok", validCsrf.body());

      HttpResponse<String> missingCsrf =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/submit"))
                  .header("X-User", "alice")
                  .header("Cookie", "XSRF-TOKEN=token123")
                  .POST(HttpRequest.BodyPublishers.noBody())
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(403, missingCsrf.statusCode());
      assertTrue(missingCsrf.body().contains("CSRF"));

      HttpResponse<String> wrongCsrf =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/submit"))
                  .header("X-User", "alice")
                  .header("Cookie", "XSRF-TOKEN=token123")
                  .header("X-CSRF-Token", "other")
                  .POST(HttpRequest.BodyPublishers.noBody())
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(403, wrongCsrf.statusCode());
    } finally {
      app.stop();
    }
    assertFalse(SecurityContextHolder.current().isAuthenticated());
  }

  @Test
  void isolatesSecurityContextAcrossConcurrentRequests() throws Exception {
    SecurityConfig securityConfig = SecurityConfig.builder().build();
    Authenticator authenticator =
        request ->
            Optional.ofNullable(request.header("X-User"))
                .map(name -> new Principal(name, Set.of("USER")));
    Application app =
        Lithe.create()
            .httpServerConfig(config())
            .use(
                SecurityMiddleware.builder(securityConfig)
                    .authenticator(authenticator)
                    .authorization((ctx, req) -> ctx.isAuthenticated())
                    .build())
            .get(
                "/whoami",
                (req, res) -> {
                  try {
                    Thread.sleep(10);
                  } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                  }
                  res.text(SecurityContextHolder.current().name());
                })
            .build();
    app.start();
    try {
      HttpClient client = client();
      int port = app.port();
      List<CompletableFuture<HttpResponse<String>>> futures = new ArrayList<>();
      for (int i = 0; i < 12; i++) {
        String user = i % 2 == 0 ? "alice" : "bob";
        futures.add(
            client.sendAsync(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/whoami"))
                    .header("X-User", user)
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString()));
      }
      for (int i = 0; i < futures.size(); i++) {
        HttpResponse<String> response = futures.get(i).get(5, TimeUnit.SECONDS);
        assertEquals(200, response.statusCode());
        assertEquals(i % 2 == 0 ? "alice" : "bob", response.body());
      }
    } finally {
      app.stop();
    }
    assertTrue(!SecurityContextHolder.current().isAuthenticated());
  }
}
