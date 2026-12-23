package io.nova.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.nova.http.HttpServerConfig;
import io.nova.json.JsonConfig;
import io.nova.json.jackson.JacksonJsonCodec;
import io.nova.security.HmacJwtService;
import io.nova.security.InMemorySessionRepository;
import io.nova.security.JwtAuthenticator;
import io.nova.security.JwtConfig;
import io.nova.security.JwtService;
import io.nova.security.RateLimitConfig;
import io.nova.security.RateLimitMiddleware;
import io.nova.security.SecurityConfig;
import io.nova.security.SecurityMiddleware;
import io.nova.security.Session;
import io.nova.security.SessionContextHolder;
import io.nova.security.SessionMiddleware;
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
                .issuer("nova-test")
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
                            "user", io.nova.security.SecurityContextHolder.current().name(),
                            "auth",
                                io.nova.security.SecurityContextHolder.current()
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
      assertTrue(setCookie.contains("NOVA_SESSION="));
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
          afterLogout.headers().firstValue("Set-Cookie").orElse("").contains("NOVA_SESSION="));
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
