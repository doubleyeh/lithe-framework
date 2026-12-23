package io.lithe.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.http.HttpServerConfig;
import io.lithe.json.JsonConfig;
import io.lithe.json.jackson.JacksonJsonCodec;
import io.lithe.security.HmacJwtService;
import io.lithe.security.InMemorySessionRepository;
import io.lithe.security.JwtAuthenticator;
import io.lithe.security.JwtConfig;
import io.lithe.security.JwtService;
import io.lithe.security.RateLimitConfig;
import io.lithe.security.RateLimitMiddleware;
import io.lithe.security.SecurityConfig;
import io.lithe.security.SecurityMiddleware;
import io.lithe.security.Session;
import io.lithe.security.SessionContextHolder;
import io.lithe.security.SessionMiddleware;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StarterSecurityExtensionsIntegrationTest {

  private static HttpServerConfig config() {
    return HttpServerConfig.builder()
        .host("127.0.0.1")
        .port(0)
        .shutdownTimeout(Duration.ofSeconds(2))
        .build();
  }

  @Test
  void authenticatesBearerJwtTokensThroughSecurityMiddleware() throws Exception {
    JwtService jwtService =
        new HmacJwtService(
            JwtConfig.builder()
                .secret("0123456789abcdef0123456789abcdef")
                .issuer("lithe-test")
                .defaultTtl(Duration.ofMinutes(5))
                .build(),
            new JacksonJsonCodec(JsonConfig.builder().build()));
    String token = jwtService.issue("alice", Map.of("authorities", List.of("ROLE_USER")));
    Application app =
        Lithe.create()
            .httpServerConfig(config())
            .use(
                SecurityMiddleware.builder(SecurityConfig.defaults())
                    .authenticator(new JwtAuthenticator(jwtService))
                    .authorization((ctx, req) -> ctx.hasAuthority("ROLE_USER"))
                    .build())
            .get(
                "/api/me",
                (req, res) ->
                    res.json(
                        Map.of(
                            "user", io.lithe.security.SecurityContextHolder.current().name(),
                            "auth",
                                io.lithe.security.SecurityContextHolder.current()
                                    .isAuthenticated())))
            .build();
    app.start();
    try {
      int port = app.port();
      HttpClient client = HttpClient.newHttpClient();
      HttpResponse<String> ok =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/me"))
                  .header("Authorization", "Bearer " + token)
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(200, ok.statusCode());
      assertTrue(ok.body().contains("\"user\":\"alice\""));

      HttpResponse<String> anonymous =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/me"))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(401, anonymous.statusCode());

      HttpResponse<String> invalid =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/me"))
                  .header("Authorization", "Bearer invalid.token.value")
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(401, invalid.statusCode());
      assertTrue(invalid.body().contains("\"code\":\"UNAUTHORIZED\""));
    } finally {
      app.stop();
    }
  }

  @Test
  void persistsSessionAttributesAcrossCookieRequestsAndInvalidates() throws Exception {
    InMemorySessionRepository repository = new InMemorySessionRepository();
    Application app =
        Lithe.create()
            .httpServerConfig(config())
            .use(SessionMiddleware.builder(repository).ttl(Duration.ofMinutes(5)).build())
            .get(
                "/counter",
                (req, res) -> {
                  Session session = SessionContextHolder.current().orElseThrow();
                  int count = (Integer) session.getAttribute("count").orElse(0);
                  session.setAttribute("count", count + 1);
                  res.text(Integer.toString(count + 1));
                })
            .get(
                "/logout",
                (req, res) -> {
                  SessionContextHolder.current().orElseThrow().invalidate();
                  res.text("bye");
                })
            .build();
    app.start();
    try {
      int port = app.port();
      HttpClient client = HttpClient.newHttpClient();
      HttpResponse<String> first =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/counter"))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(200, first.statusCode());
      assertEquals("1", first.body());
      String setCookie = first.headers().firstValue("Set-Cookie").orElse("");
      assertTrue(setCookie.contains("LITHE_SESSION="));
      assertTrue(setCookie.contains("HttpOnly"));
      String cookie = setCookie.substring(0, setCookie.indexOf(';'));

      HttpResponse<String> second =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/counter"))
                  .header("Cookie", cookie)
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals("2", second.body());
      assertTrue(second.headers().firstValue("Set-Cookie").isEmpty());

      HttpResponse<String> logout =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/logout"))
                  .header("Cookie", cookie)
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals("bye", logout.body());

      HttpResponse<String> afterLogout =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/counter"))
                  .header("Cookie", cookie)
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals("1", afterLogout.body());
      assertTrue(
          afterLogout.headers().firstValue("Set-Cookie").orElse("").contains("LITHE_SESSION="));
    } finally {
      app.stop();
    }
    assertTrue(SessionContextHolder.current().isEmpty());
  }

  @Test
  void enforcesRateLimitAndReturnsRetryAfter() throws Exception {
    Application app =
        Lithe.create()
            .httpServerConfig(config())
            .use(RateLimitMiddleware.builder(new RateLimitConfig(2, Duration.ofMinutes(1))).build())
            .get("/ping", (req, res) -> res.text("pong"))
            .build();
    app.start();
    try {
      int port = app.port();
      HttpClient client = HttpClient.newHttpClient();
      for (int i = 0; i < 2; i++) {
        HttpResponse<String> response =
            client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/ping"))
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertEquals("pong", response.body());
      }
      HttpResponse<String> limited =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/ping"))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(429, limited.statusCode());
      assertTrue(limited.body().contains("\"code\":\"RATE_LIMITED\""));
      assertEquals("60", limited.headers().firstValue("Retry-After").orElse(""));
    } finally {
      app.stop();
    }
  }
}
