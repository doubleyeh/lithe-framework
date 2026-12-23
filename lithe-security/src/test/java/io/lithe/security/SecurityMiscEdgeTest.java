package io.lithe.security;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.common.HttpMethod;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class SecurityMiscEdgeTest {

  @Test
  void passwordJwtConfigAndAuthenticatorEdges() {
    assertDoesNotThrow(() -> new Pbkdf2PasswordEncoder());
    assertThrows(
        IllegalArgumentException.class,
        () -> JwtConfig.builder().secret("0123456789abcdef0123456789abcdef").issuer(" ").build());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            JwtConfig.builder()
                .secret("0123456789abcdef0123456789abcdef")
                .defaultTtl(Duration.ZERO)
                .build());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            JwtConfig.builder()
                .secret("0123456789abcdef0123456789abcdef")
                .defaultTtl(Duration.ofSeconds(-1))
                .build());
    JwtService jwt =
        new HmacJwtService(
            JwtConfig.builder().secret("0123456789abcdef0123456789abcdef").build(),
            new io.lithe.json.jackson.JacksonJsonCodec(io.lithe.json.JsonConfig.builder().build()));
    JwtAuthenticator authenticator = new JwtAuthenticator(jwt);
    SecurityEdgeTest.FakeRequest request = new SecurityEdgeTest.FakeRequest();
    assertTrue(authenticator.authenticate(request).isEmpty());
    request.headers.put("Authorization", List.of("Basic abc"));
    assertTrue(authenticator.authenticate(request).isEmpty());
    request.headers.put("Authorization", List.of("Bearer "));
    assertThrows(LitheSecurityException.class, () -> authenticator.authenticate(request));
    request.headers.put("Authorization", List.of("Bearer " + jwt.issue("u", Map.of())));
    assertEquals("u", authenticator.authenticate(request).orElseThrow().name());
  }

  @Test
  void securityConfigValidationEdges() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new SecurityConfig(
                true, Arrays.asList((String) null), List.of(), List.of(), false, false, "H", "C"));
    SecurityConfig config =
        new SecurityConfig(
            true, List.of(""), List.of(" get "), List.of(""), false, false, "H", "C");
    assertTrue(config.corsAllowedOrigins().isEmpty());
    assertEquals(List.of("GET"), config.corsAllowedMethods());
    assertEquals(List.of("*"), config.corsAllowedHeaders());
  }

  @Test
  void rateLimitMiddlewareBranches() throws Exception {
    assertThrows(NullPointerException.class, () -> RateLimitMiddleware.builder(null));
    RateLimitConfig cfg = new RateLimitConfig(1, Duration.ofMillis(1500));
    assertThrows(NullPointerException.class, () -> RateLimitMiddleware.builder(cfg).limiter(null));
    assertThrows(
        NullPointerException.class, () -> RateLimitMiddleware.builder(cfg).keyResolver(null));
    AtomicReference<String> seenKey = new AtomicReference<>();
    RateLimiter limiter =
        key -> {
          seenKey.set(key);
          return key.equals("allow");
        };
    RateLimitMiddleware mw =
        RateLimitMiddleware.builder(cfg).limiter(limiter).keyResolver(req -> null).build();
    SecurityEdgeTest.FakeRequest req = new SecurityEdgeTest.FakeRequest();
    SecurityEdgeTest.FakeResponse res = new SecurityEdgeTest.FakeResponse();
    AtomicInteger calls = new AtomicInteger();
    mw.apply(req, res, calls::incrementAndGet);
    assertEquals("unknown", seenKey.get());
    assertEquals(0, calls.get());
    assertEquals(429, res.status);
    assertTrue(res.headers.containsKey("Retry-After"));
    RateLimitMiddleware allow =
        RateLimitMiddleware.builder(cfg).limiter(limiter).keyResolver(r -> "allow").build();
    SecurityEdgeTest.FakeResponse allowRes = new SecurityEdgeTest.FakeResponse();
    allow.apply(req, allowRes, calls::incrementAndGet);
    assertEquals(1, calls.get());
    assertEquals(200, allowRes.status);

    SecurityEdgeTest.FakeResponse committed = new SecurityEdgeTest.FakeResponse();
    committed.committed = true;
    RateLimitMiddleware deny =
        RateLimitMiddleware.builder(cfg).limiter(k -> false).keyResolver(r -> "deny").build();
    deny.apply(req, committed, calls::incrementAndGet);
    assertTrue(committed.aborted);

    RateLimitMiddleware defaultKey = RateLimitMiddleware.builder(cfg).limiter(limiter).build();
    SecurityEdgeTest.FakeRequest noRemote = new SecurityEdgeTest.FakeRequest();
    SecurityEdgeTest.FakeResponse okRes = new SecurityEdgeTest.FakeResponse();
    defaultKey.apply(noRemote, okRes, () -> {});
    assertEquals("unknown", seenKey.get());
  }

  @Test
  void securityMiddlewareCookieParsingAndSessionGetters() throws Exception {
    SecurityConfig cfg = SecurityConfig.builder().csrfEnabled(true).build();
    SecurityMiddleware mw = SecurityMiddleware.builder(cfg).build();
    SecurityEdgeTest.FakeRequest req = new SecurityEdgeTest.FakeRequest();
    req.method = HttpMethod.POST;
    req.headers.put("Cookie", List.of("bad; XSRF-TOKEN=", "lithelue"));
    req.headers.put("X-CSRF-Token", List.of("t"));
    SecurityEdgeTest.FakeResponse res = new SecurityEdgeTest.FakeResponse();
    mw.apply(req, res, () -> {});
    assertEquals(403, res.status);

    SecurityEdgeTest.FakeRequest req2 = new SecurityEdgeTest.FakeRequest();
    req2.method = HttpMethod.POST;
    req2.headers.put("Cookie", List.of("other=1"));
    SecurityEdgeTest.FakeResponse res2 = new SecurityEdgeTest.FakeResponse();
    mw.apply(req2, res2, () -> {});
    assertEquals(403, res2.status);

    InMemorySessionRepository repo = new InMemorySessionRepository();
    Session session = repo.create(Duration.ofMinutes(1));
    assertNotNull(session.createdAt());
    assertNotNull(session.expiresAt());
    assertNotNull(session.snapshotAttributes());
    session.setAttribute("a", 1);
    assertEquals(Map.of("a", 1), session.snapshotAttributes());
  }
}
