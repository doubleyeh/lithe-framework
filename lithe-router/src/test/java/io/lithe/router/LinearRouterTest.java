package io.lithe.router;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.common.HttpMethod;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LinearRouterTest {

  private Router router(RouteDefinition... definitions) {
    RouteTableBuilder builder = new RouteTableBuilder();
    for (RouteDefinition definition : definitions) {
      builder.add(definition);
    }
    return builder.build();
  }

  @Test
  void matchesStaticPathParamsAndDecoding() {
    Router router =
        router(
            new RouteDefinition(HttpMethod.GET, "/users/me", "me"),
            new RouteDefinition(HttpMethod.GET, "/users/{id}", "user"));
    MatchResult result = router.match(HttpMethod.GET, "/users/a%20b");
    assertEquals(MatchResult.Kind.MATCHED, result.kind());
    assertEquals("user", result.routeId());
    assertEquals("a b", result.pathParams().get("id"));
    assertEquals(1, result.pathParams().size());
    assertEquals("id", result.pathParams().nameAt(0));

    MatchResult staticMatch = router.match(HttpMethod.GET, "/users/me");
    assertEquals("me", staticMatch.routeId());
  }

  @Test
  void prefersStaticAtFirstDifferingSegment() {
    Router router =
        router(
            new RouteDefinition(HttpMethod.GET, "/{a}/b", "dynamic-first"),
            new RouteDefinition(HttpMethod.GET, "/a/{b}", "static-first"));
    assertEquals("static-first", router.match(HttpMethod.GET, "/a/b").routeId());
  }

  @Test
  void trailingSlashIsDistinct() {
    Router router = router(new RouteDefinition(HttpMethod.GET, "/users", "users"));
    assertEquals(MatchResult.Kind.NOT_FOUND, router.match(HttpMethod.GET, "/users/").kind());
    assertEquals(MatchResult.Kind.NOT_FOUND, router.match(HttpMethod.GET, "//users").kind());
  }

  @Test
  void detectsStructuralConflictRegardlessOfVariableName() {
    RouteTableBuilder builder = new RouteTableBuilder();
    builder.add(new RouteDefinition(HttpMethod.GET, "/users/{id}", "a"));
    builder.add(new RouteDefinition(HttpMethod.GET, "/users/{name}", "b"));
    LitheRouterException ex = assertThrows(LitheRouterException.class, builder::build);
    assertEquals(LitheRouterException.Reason.ROUTE_CONFLICT, ex.reason());

    Router crossMethod =
        router(
            new RouteDefinition(HttpMethod.GET, "/users/{id}", "get"),
            new RouteDefinition(HttpMethod.POST, "/users/{name}", "post"));
    assertEquals(2, crossMethod.routeCount());
  }

  @Test
  void validatesPatternsAndFreezesBuilder() {
    assertThrows(
        LitheRouterException.class,
        () -> router(new RouteDefinition(HttpMethod.GET, "users/{id}", "a")));
    assertThrows(
        LitheRouterException.class,
        () -> router(new RouteDefinition(HttpMethod.GET, "/users//{id}", "a")));
    assertThrows(
        LitheRouterException.class,
        () -> router(new RouteDefinition(HttpMethod.GET, "/users/{1id}", "a")));
    assertThrows(
        LitheRouterException.class,
        () -> router(new RouteDefinition(HttpMethod.GET, "/users/{id}/{id}", "a")));
    RouteTableBuilder builder = new RouteTableBuilder();
    builder.add(new RouteDefinition(HttpMethod.GET, "/", "root"));
    Router frozen = builder.build();
    assertThrows(
        IllegalStateException.class,
        () -> builder.add(new RouteDefinition(HttpMethod.GET, "/a", "a")));
    assertThrows(IllegalStateException.class, builder::build);
    assertEquals("root", frozen.match(HttpMethod.GET, "/").routeId());
  }

  @Test
  void methodNotAllowedProvidesCompleteAllowSet() {
    Router router = router(new RouteDefinition(HttpMethod.GET, "/users", "users"));
    MatchResult result = router.match(HttpMethod.DELETE, "/users");
    assertEquals(MatchResult.Kind.METHOD_NOT_ALLOWED, result.kind());
    assertNull(result.routeId());
    assertEquals(
        Set.of(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS), result.allowedMethods());
  }

  @Test
  void headFallsBackToGetAndExplicitHeadWins() {
    Router fallback = router(new RouteDefinition(HttpMethod.GET, "/users", "get"));
    MatchResult head = fallback.match(HttpMethod.HEAD, "/users");
    assertEquals(MatchResult.Kind.MATCHED, head.kind());
    assertEquals("get", head.routeId());

    Router explicit =
        router(
            new RouteDefinition(HttpMethod.GET, "/users", "get"),
            new RouteDefinition(HttpMethod.HEAD, "/users", "head"));
    assertEquals("head", explicit.match(HttpMethod.HEAD, "/users").routeId());
  }

  @Test
  void optionsExplicitWinsAndAutoRequiresExistingPath() {
    Router router =
        router(
            new RouteDefinition(HttpMethod.GET, "/users", "get"),
            new RouteDefinition(HttpMethod.OPTIONS, "/users", "options"));
    assertEquals("options", router.match(HttpMethod.OPTIONS, "/users").routeId());

    Router auto = router(new RouteDefinition(HttpMethod.POST, "/users", "post"));
    MatchResult options = auto.match(HttpMethod.OPTIONS, "/users");
    assertEquals(MatchResult.Kind.METHOD_NOT_ALLOWED, options.kind());
    assertTrue(options.allowedMethods().contains(HttpMethod.OPTIONS));
    assertEquals(MatchResult.Kind.NOT_FOUND, auto.match(HttpMethod.OPTIONS, "/missing").kind());
  }

  @Test
  void rejectsInvalidPathEncodingBeforeLookup() {
    Router router = router(new RouteDefinition(HttpMethod.GET, "/users", "users"));
    for (String path :
        new String[] {
          "/users/%",
          "/users/%ZZ",
          "/users/%2F",
          "/users/a%2fb",
          "/users/%00",
          "/users/%C3%28",
          "/users/\u0001",
          "users"
        }) {
      LitheRouterException ex =
          assertThrows(LitheRouterException.class, () -> router.match(HttpMethod.GET, path), path);
      assertEquals(LitheRouterException.Reason.INVALID_PATH, ex.reason(), path);
    }
  }

  @Test
  void percentEncodedStaticCharactersRemainRawAndDoubleEncodedSlashDecodesOnce() {
    Router router =
        router(
            new RouteDefinition(HttpMethod.GET, "/users/me", "static"),
            new RouteDefinition(HttpMethod.GET, "/users/{id}", "dynamic"));
    assertEquals("dynamic", router.match(HttpMethod.GET, "/users/%6De").routeId());
    MatchResult result = router.match(HttpMethod.GET, "/users/a%252Fb");
    assertEquals("dynamic", result.routeId());
    assertEquals("a%2Fb", result.pathParams().get("id"));
  }

  @Test
  void missingParamReturnsNull() {
    Router router = router(new RouteDefinition(HttpMethod.GET, "/users/{id}", "user"));
    PathParams params = router.match(HttpMethod.GET, "/users/42").pathParams();
    assertEquals("42", params.get("id"));
    assertNull(params.get("other"));
    assertNotNull(params);
    assertFalse(router.match(HttpMethod.GET, "/none").pathParams().size() > 0);
  }
}
