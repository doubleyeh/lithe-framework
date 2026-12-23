package io.lithe.router;

import io.lithe.common.HttpMethod;
import io.lithe.router.PathParser.ParsedPath;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Segment-trie router replacing linear route scanning.
 *
 * <p>Shares common static prefixes across routes; matching walks only the segments of the requested
 * path, with static children explored before variable children. Match precedence, HEAD-to-GET
 * fallback, OPTIONS and 405 allowed-method reporting match the previous linear implementation.
 */
final class TreeRouter implements Router {

  private final Node root = new Node();
  private final int routeCount;

  TreeRouter(List<CompiledRoute> routes) {
    this.routeCount = routes.size();
    for (CompiledRoute route : routes) {
      Node current = root;
      for (Segment segment : route.segments()) {
        current =
            segment.variable()
                ? current.variableChild()
                : current.staticChildren.computeIfAbsent(segment.text(), unused -> new Node());
      }
      current.routes.put(route.method(), route);
    }
  }

  @Override
  public MatchResult match(HttpMethod method, String rawPath) {
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(rawPath, "rawPath");
    ParsedPath path = PathParser.parseAndValidate(rawPath, false);
    List<CompiledRoute> matches = new ArrayList<>();
    collect(root, 0, path.rawSegments(), matches);
    if (matches.isEmpty()) {
      return MatchResult.notFound();
    }

    Set<HttpMethod> allowed = EnumSet.noneOf(HttpMethod.class);
    for (CompiledRoute route : matches) {
      allowed.add(route.method());
    }
    if (allowed.contains(HttpMethod.GET)) {
      allowed.add(HttpMethod.HEAD);
    }
    allowed.add(HttpMethod.OPTIONS);

    CompiledRoute winner = bestForMethod(matches, method);
    if (winner == null && method == HttpMethod.HEAD) {
      winner = bestForMethod(matches, HttpMethod.GET);
    }
    if (winner == null) {
      return MatchResult.methodNotAllowed(EnumSet.copyOf(allowed));
    }
    return MatchResult.matched(
        winner.definition().routeId(), buildParams(winner, path.decodedSegments()));
  }

  private void collect(Node node, int depth, String[] rawSegments, List<CompiledRoute> matches) {
    if (depth == rawSegments.length) {
      matches.addAll(node.routes.values());
      return;
    }
    Node staticNext = node.staticChildren.get(rawSegments[depth]);
    if (staticNext != null) {
      collect(staticNext, depth + 1, rawSegments, matches);
    }
    if (node.variableChild != null) {
      collect(node.variableChild, depth + 1, rawSegments, matches);
    }
  }

  private static CompiledRoute bestForMethod(List<CompiledRoute> matches, HttpMethod method) {
    CompiledRoute best = null;
    for (CompiledRoute candidate : matches) {
      if (candidate.method() != method) continue;
      if (best == null || specificity(candidate) > specificity(best)) {
        best = candidate;
      }
    }
    return best;
  }

  private static int specificity(CompiledRoute route) {
    int score = 0;
    for (Segment segment : route.segments()) {
      if (!segment.variable()) score++;
    }
    return score;
  }

  private static PathParams buildParams(CompiledRoute route, String[] decodedSegments) {
    List<String> names = new ArrayList<>();
    List<String> values = new ArrayList<>();
    for (int i = 0; i < route.segments().size(); i++) {
      Segment segment = route.segments().get(i);
      if (segment.variable()) {
        names.add(segment.text());
        values.add(decodedSegments[i]);
      }
    }
    return new SimplePathParams(names.toArray(String[]::new), values.toArray(String[]::new));
  }

  @Override
  public int routeCount() {
    return routeCount;
  }

  private static final class Node {
    final Map<String, Node> staticChildren = new LinkedHashMap<>();
    Node variableChild;
    final Map<HttpMethod, CompiledRoute> routes = new EnumMap<>(HttpMethod.class);

    Node variableChild() {
      if (variableChild == null) variableChild = new Node();
      return variableChild;
    }
  }
}
