package io.lithe.security;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.common.HttpMethod;
import io.lithe.web.RequestContext;
import io.lithe.web.ResponseContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class SecurityEdgeTest {

  static final class FakeRequest implements RequestContext {
    HttpMethod method = HttpMethod.GET;
    String path = "/";
    final Map<String, List<String>> headers = new LinkedHashMap<>();

    @Override
    public HttpMethod method() {
      return method;
    }

    @Override
    public String path() {
      return path;
    }

    @Override
    public io.lithe.router.PathParams pathParams() {
      return null;
    }

    @Override
    public String pathParam(String name) {
      return null;
    }

    @Override
    public String queryParam(String name) {
      return null;
    }

    @Override
    public List<String> queryParams(String name) {
      return List.of();
    }

    @Override
    public String header(String name) {
      for (var e : headers.entrySet())
        if (e.getKey().equalsIgnoreCase(name) && !e.getValue().isEmpty())
          return e.getValue().get(0);
      return null;
    }

    @Override
    public List<String> headers(String name) {
      return headers.getOrDefault(name, List.of());
    }

    @Override
    public long contentLength() {
      return -1;
    }

    @Override
    public byte[] body() {
      return new byte[0];
    }

    @Override
    public <T> T jsonBody(java.lang.reflect.Type type) {
      return null;
    }

    @Override
    public String remoteAddress() {
      return null;
    }
  }

  static class FakeResponse implements ResponseContext {
    int status = 200;
    final Map<String, String> headers = new LinkedHashMap<>();
    StringBuilder body = new StringBuilder();
    boolean committed;
    boolean aborted;

    @Override
    public void status(int code) {
      status = code;
    }

    @Override
    public int status() {
      return status;
    }

    @Override
    public void header(String name, String value) {
      headers.put(name, value);
    }

    @Override
    public void addHeader(String name, String value) {
      headers.put(name, value);
    }

    @Override
    public void text(String text) {
      committed = true;
      body.append(text);
    }

    @Override
    public void json(Object value) {
      committed = true;
      body.append(value);
    }

    @Override
    public void json(int code, Object value) {
      status = code;
      committed = true;
      body.append(value);
    }

    @Override
    public void bytes(byte[] data) {
      committed = true;
      body.append(new String(data));
    }

    @Override
    public boolean isCommitted() {
      return committed;
    }

    @Override
    public void abort() {
      aborted = true;
      committed = true;
    }
  }

  static final class MutableClock extends Clock {
    Instant now = Instant.parse("2026-01-01T00:00:00Z");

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
      return now;
    }
  }

  @Test
  void pbkdf2EncoderValidationAndMatching() {
    assertThrows(IllegalArgumentException.class, () -> new Pbkdf2PasswordEncoder(100));
    Pbkdf2PasswordEncoder encoder = new Pbkdf2PasswordEncoder(10_000);
    assertThrows(NullPointerException.class, () -> encoder.encode(null));
    assertThrows(IllegalArgumentException.class, () -> encoder.encode(""));
    String hash = encoder.encode("secret");
    assertTrue(hash.startsWith("pbkdf2_sha256$10000$"));
    assertTrue(encoder.matches("secret", hash));
    assertFalse(encoder.matches("wrong", hash));
    assertFalse(encoder.matches(null, hash));
    assertFalse(encoder.matches("secret", null));
    assertFalse(encoder.matches("secret", "pbkdf2_sha256$100$abc$def"));
    assertFalse(encoder.matches("secret", "bad$10000$abc$def"));
    assertFalse(encoder.matches("secret", "pbkdf2_sha256$abc$abc$def"));
    assertFalse(encoder.matches("secret", "pbkdf2_sha256$10000$!!!$def"));
    assertFalse(encoder.matches("secret", "pbkdf2_sha256$10000$$def"));
  }

  @Test
  void rateLimiterWindowsAndEviction() throws Exception {
    assertThrows(NullPointerException.class, () -> new FixedWindowRateLimiter(null));
    assertThrows(
        IllegalArgumentException.class,
        () -> new FixedWindowRateLimiter(new RateLimitConfig(1, Duration.ofSeconds(1)), 0));
    FixedWindowRateLimiter limiter =
        new FixedWindowRateLimiter(new RateLimitConfig(2, Duration.ofMillis(30)), 2);
    assertThrows(NullPointerException.class, () -> limiter.tryAcquire(null));
    assertTrue(limiter.tryAcquire("a"));
    assertTrue(limiter.tryAcquire("a"));
    assertFalse(limiter.tryAcquire("a"));
    Thread.sleep(40);
    assertTrue(limiter.tryAcquire("a"));
    assertTrue(limiter.tryAcquire("b"));
    Thread.sleep(40);
    assertTrue(limiter.tryAcquire("c"));
  }

  @Test
  void sessionRepositoryLifecycleEvictionAndCleanup() {
    assertThrows(
        IllegalArgumentException.class, () -> new InMemorySessionRepository(0, Clock.systemUTC()));
    assertThrows(NullPointerException.class, () -> new InMemorySessionRepository(2, null));
    MutableClock clock = new MutableClock();
    InMemorySessionRepository repo = new InMemorySessionRepository(2, clock);
    assertThrows(NullPointerException.class, () -> repo.create(null));
    assertThrows(IllegalArgumentException.class, () -> repo.create(Duration.ZERO));
    assertThrows(IllegalArgumentException.class, () -> repo.create(Duration.ofSeconds(-1)));
    Session first = repo.create(Duration.ofMinutes(1));
    clock.now = clock.now.plusSeconds(5);
    Session second = repo.create(Duration.ofMinutes(1));
    assertTrue(repo.size() == 2);
    Session third = repo.create(Duration.ofMinutes(1));
    assertEquals(2, repo.size());
    assertTrue(repo.find(first.id()).isEmpty());
    assertTrue(repo.find(" ").isEmpty());
    assertTrue(repo.find(null).isEmpty());
    assertTrue(repo.find("missing").isEmpty());
    assertTrue(repo.find(second.id()).isPresent());
    repo.delete(null);
    repo.delete(second.id());
    assertTrue(repo.find(second.id()).isEmpty());
    clock.now = clock.now.plus(Duration.ofMinutes(5));
    assertTrue(repo.find(third.id()).isEmpty());
    Session fourth = repo.create(Duration.ofMinutes(1));
    fourth.invalidate();
    clock.now = clock.now.plusSeconds(1);
    repo.cleanupExpired();
    assertEquals(0, repo.size());
  }

  @Test
  void sessionMiddlewareCookiesAndCleanup() throws Exception {
    assertThrows(NullPointerException.class, () -> SessionMiddleware.builder(null));
    InMemorySessionRepository repo = new InMemorySessionRepository();
    assertThrows(
        IllegalArgumentException.class,
        () -> SessionMiddleware.builder(repo).ttl(Duration.ZERO).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> SessionMiddleware.builder(repo).cookieName(" ").build());
    SessionMiddleware middleware =
        SessionMiddleware.builder(repo).cookieName("SID").secureCookie(true).build();

    FakeRequest request = new FakeRequest();
    FakeResponse response = new FakeResponse();
    AtomicReference<String> id = new AtomicReference<>();
    middleware.apply(
        request,
        response,
        () -> {
          Session s = SessionContextHolder.current().orElseThrow();
          id.set(s.id());
          s.setAttribute("k", "v");
          assertEquals("v", s.getAttribute("k").orElseThrow());
          assertTrue(s.attributeNames().contains("k"));
          s.removeAttribute("k");
          assertTrue(s.getAttribute("k").isEmpty());
        });
    assertTrue(SessionContextHolder.current().isEmpty());
    assertTrue(response.headers.get("Set-Cookie").contains("Secure"));
    assertTrue(response.headers.get("Set-Cookie").contains("SID=" + id.get()));

    // existing session via cookie
    FakeRequest second = new FakeRequest();
    second.headers.put("Cookie", List.of("other=1; SID=" + id.get()));
    FakeResponse secondRes = new FakeResponse();
    middleware.apply(second, secondRes, () -> {});
    assertFalse(secondRes.headers.containsKey("Set-Cookie"));

    // OPTIONS does not set cookie
    FakeRequest options = new FakeRequest();
    options.method = HttpMethod.OPTIONS;
    FakeResponse optionsRes = new FakeResponse();
    middleware.apply(options, optionsRes, () -> {});
    assertFalse(optionsRes.headers.containsKey("Set-Cookie"));

    // invalidated session removed
    FakeRequest inv = new FakeRequest();
    FakeResponse invRes = new FakeResponse();
    middleware.apply(inv, invRes, () -> SessionContextHolder.current().orElseThrow().invalidate());
    assertTrue(SessionContextHolder.current().isEmpty());

    // empty cookie value -> new session
    FakeRequest emptyCookie = new FakeRequest();
    emptyCookie.headers.put("Cookie", List.of("SID="));
    FakeResponse emptyRes = new FakeResponse();
    middleware.apply(emptyCookie, emptyRes, () -> {});
    assertTrue(emptyRes.headers.containsKey("Set-Cookie"));
  }

  @Test
  void securityMiddlewareCorsCsrfAndAuthBranches() throws Exception {
    SecurityConfig config =
        SecurityConfig.builder()
            .corsAllowedOrigins("*")
            .corsAllowCredentials(false)
            .csrfEnabled(true)
            .build();
    SecurityMiddleware middleware = SecurityMiddleware.builder(config).build();

    // CSRF missing on POST
    FakeRequest post = new FakeRequest();
    post.method = HttpMethod.POST;
    FakeResponse postRes = new FakeResponse();
    middleware.apply(post, postRes, () -> {});
    assertEquals(403, postRes.status);
    assertTrue(postRes.body.toString().contains("CSRF"));

    // CORS wildcard non-preflight
    FakeRequest cors = new FakeRequest();
    cors.headers.put("Origin", List.of("http://x"));
    FakeResponse corsRes = new FakeResponse();
    middleware.apply(cors, corsRes, () -> {});
    assertEquals("*", corsRes.headers.get("Access-Control-Allow-Origin"));

    // preflight with wildcard headers and requested headers
    FakeRequest pre = new FakeRequest();
    pre.method = HttpMethod.OPTIONS;
    pre.headers.put("Origin", List.of("http://x"));
    pre.headers.put("Access-Control-Request-Method", List.of("POST"));
    pre.headers.put("Access-Control-Request-Headers", List.of("X-A"));
    FakeResponse preRes = new FakeResponse();
    middleware.apply(pre, preRes, () -> {});
    assertEquals(204, preRes.status);
    assertEquals("X-A", preRes.headers.get("Access-Control-Allow-Headers"));

    // disallowed origin preflight -> 403, non-preflight passes through
    SecurityConfig restricted =
        SecurityConfig.builder()
            .corsAllowedOrigins("http://ok")
            .corsAllowedHeaders(List.of("X-A"))
            .build();
    SecurityMiddleware restrictedMw = SecurityMiddleware.builder(restricted).build();
    FakeRequest badPre = new FakeRequest();
    badPre.method = HttpMethod.OPTIONS;
    badPre.headers.put("Origin", List.of("http://evil"));
    badPre.headers.put("Access-Control-Request-Method", List.of("GET"));
    FakeResponse badPreRes = new FakeResponse();
    restrictedMw.apply(badPre, badPreRes, () -> {});
    assertEquals(403, badPreRes.status);

    FakeRequest badOrigin = new FakeRequest();
    badOrigin.headers.put("Origin", List.of("http://evil"));
    FakeResponse badOriginRes = new FakeResponse();
    restrictedMw.apply(badOrigin, badOriginRes, () -> {});
    assertFalse(badOriginRes.headers.containsKey("Access-Control-Allow-Origin"));

    FakeRequest okPre = new FakeRequest();
    okPre.method = HttpMethod.OPTIONS;
    okPre.headers.put("Origin", List.of("http://ok"));
    okPre.headers.put("Access-Control-Request-Method", List.of("GET"));
    FakeResponse okPreRes = new FakeResponse();
    restrictedMw.apply(okPre, okPreRes, () -> {});
    assertEquals("http://ok", okPreRes.headers.get("Access-Control-Allow-Origin"));
    assertEquals("X-A", okPreRes.headers.get("Access-Control-Allow-Headers"));

    // credentials true branch
    SecurityConfig creds =
        SecurityConfig.builder().corsAllowedOrigins("http://ok").corsAllowCredentials(true).build();
    FakeRequest credReq = new FakeRequest();
    credReq.headers.put("Origin", List.of("http://ok"));
    FakeResponse credRes = new FakeResponse();
    SecurityMiddleware.builder(creds).build().apply(credReq, credRes, () -> {});
    assertEquals("true", credRes.headers.get("Access-Control-Allow-Credentials"));

    // authentication exception -> 401; authorization exception -> 403
    FakeRequest authReq = new FakeRequest();
    FakeResponse authRes = new FakeResponse();
    SecurityMiddleware.builder(SecurityConfig.builder().build())
        .authenticator(
            r -> {
              throw new LitheSecurityException(LitheSecurityException.Reason.INVALID_TOKEN, "x");
            })
        .build()
        .apply(authReq, authRes, () -> {});
    assertEquals(401, authRes.status);

    FakeResponse policyRes = new FakeResponse();
    SecurityMiddleware.builder(SecurityConfig.builder().build())
        .authorization(
            (ctx, req) -> {
              throw new LitheSecurityException(LitheSecurityException.Reason.INVALID_TOKEN, "x");
            })
        .build()
        .apply(authReq, policyRes, () -> {});
    assertEquals(403, policyRes.status);

    FakeResponse denyRes = new FakeResponse();
    SecurityMiddleware.builder(SecurityConfig.builder().build())
        .authorization((ctx, req) -> false)
        .build()
        .apply(authReq, denyRes, () -> {});
    assertEquals(401, denyRes.status);

    FakeResponse authDenyRes = new FakeResponse();
    SecurityMiddleware.builder(SecurityConfig.builder().build())
        .authenticator(r -> Optional.of(new Principal("u", Set.of("X"))))
        .authorization((ctx, req) -> false)
        .build()
        .apply(authReq, authDenyRes, () -> {});
    assertEquals(403, authDenyRes.status);

    // committed response error path aborts
    FakeRequest committedReq = new FakeRequest();
    committedReq.method = HttpMethod.POST;
    FakeResponse committedRes =
        new FakeResponse() {
          @Override
          public void json(int code, Object value) {
            committed = true;
          }
        };
    committedRes.committed = true;
    SecurityMiddleware.builder(config).build().apply(committedReq, committedRes, () -> {});
    assertTrue(committedRes.aborted);
  }

  @Test
  void securityConfigValidationAndBuilderDefaults() {
    SecurityConfig defaults = SecurityConfig.defaults();
    assertTrue(defaults.securityHeaders());
    assertFalse(defaults.csrfEnabled());
    assertFalse(defaults.corsAllowCredentials());
    assertThrows(
        IllegalArgumentException.class,
        () -> SecurityConfig.builder().corsAllowedOrigins("*").corsAllowCredentials(true).build());
    assertThrows(
        IllegalArgumentException.class,
        () -> SecurityConfig.builder().corsAllowedOrigins("ftp://x").build());
    assertThrows(
        IllegalArgumentException.class, () -> SecurityConfig.builder().csrfHeaderName(" ").build());
    assertThrows(
        IllegalArgumentException.class, () -> SecurityConfig.builder().csrfCookieName(" ").build());
    SecurityConfig all =
        SecurityConfig.builder()
            .securityHeaders(false)
            .corsAllowedOrigins(" http://a ", "", "http://b")
            .corsAllowedMethods(List.of(" get ", ""))
            .corsAllowedHeaders(List.of("X"))
            .csrfEnabled(true)
            .csrfHeaderName("X-H")
            .csrfCookieName("X-C")
            .build();
    assertEquals(List.of("http://a", "http://b"), all.corsAllowedOrigins());
    assertEquals(List.of("GET"), all.corsAllowedMethods());
    assertEquals(List.of("X"), all.corsAllowedHeaders());
    assertFalse(all.securityHeaders());
  }
}
