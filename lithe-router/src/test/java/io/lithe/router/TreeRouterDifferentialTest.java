package io.lithe.router;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.lithe.common.HttpMethod;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Verifies TreeRouter and LinearRouter agree on match results and precedence. */
class TreeRouterDifferentialTest {

  private static final List<RouteDefinition> ROUTES =
      List.of(
          new RouteDefinition(HttpMethod.GET, "/", "root"),
          new RouteDefinition(HttpMethod.GET, "/users/me", "me"),
          new RouteDefinition(HttpMethod.GET, "/users/{id}", "user-by-id"),
          new RouteDefinition(HttpMethod.DELETE, "/users/{id}", "delete-user"),
          new RouteDefinition(HttpMethod.GET, "/users/{id}/posts/{postId}", "user-post"),
          new RouteDefinition(HttpMethod.GET, "/users/featured/posts/{postId}", "featured-post"),
          new RouteDefinition(HttpMethod.POST, "/users/{id}/posts", "create-post"),
          new RouteDefinition(HttpMethod.GET, "/a/{x}/b/{y}/c", "deep"));

  private static List<CompiledRoute> compiled() {
    return ROUTES.stream()
        .map(
            d -> {
              String[] segments = PathParser.split(d.pattern());
              java.util.List<Segment> parsed = new java.util.ArrayList<>();
              for (String s : segments) {
                parsed.add(
                    new Segment(
                        s.startsWith("{"), s.startsWith("{") ? s.substring(1, s.length() - 1) : s));
              }
              return new CompiledRoute(d, d.method(), parsed, d.pattern());
            })
        .toList();
  }

  @Test
  void treeRouterMatchesLinearRouterAcrossPathsAndMethods() {
    LinearRouter linear = new LinearRouter(compiled());
    TreeRouter tree = new TreeRouter(compiled());
    String[] paths = {
      "/", "/users/me", "/users/42", "/users/42/posts/7", "/users/featured/posts/7",
      "/users/42/posts", "/a/1/b/2/c", "/unknown", "/users/42/unknown", "/users/me/posts/1"
    };
    for (HttpMethod method :
        List.of(
            HttpMethod.GET,
            HttpMethod.HEAD,
            HttpMethod.POST,
            HttpMethod.DELETE,
            HttpMethod.OPTIONS)) {
      for (String path : paths) {
        MatchResult expected = linear.match(method, path);
        MatchResult actual = tree.match(method, path);
        assertEquals(expected.kind(), actual.kind(), method + " " + path);
        assertEquals(expected.routeId(), actual.routeId(), method + " " + path);
        assertEquals(expected.allowedMethods(), actual.allowedMethods(), method + " " + path);
        assertEquals(expected.pathParams().size(), actual.pathParams().size(), method + " " + path);
        for (int i = 0; i < expected.pathParams().size(); i++) {
          assertEquals(
              expected.pathParams().nameAt(i), actual.pathParams().nameAt(i), method + " " + path);
          assertEquals(
              expected.pathParams().valueAt(i),
              actual.pathParams().valueAt(i),
              method + " " + path);
        }
      }
    }
  }
}
