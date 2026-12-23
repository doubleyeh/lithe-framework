package io.lithe.router;

import io.lithe.common.HttpMethod;
import io.lithe.router.PathParser.ParsedPath;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

final class LinearRouter implements Router {

  private final List<CompiledRoute> routes;
  private final int routeCount;

  LinearRouter(List<CompiledRoute> routes) {
    this.routes = routes;
    this.routeCount = routes.size();
  }

  @Override
  public MatchResult match(HttpMethod method, String rawPath) {
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(rawPath, "rawPath");
    ParsedPath path = PathParser.parseAndValidate(rawPath, false);

    List<Match> matches = new ArrayList<>();
    for (CompiledRoute route : routes) {
      if (route.segments().size() != path.rawSegments().length) {
        continue;
      }
      if (matchesPath(route, path.rawSegments())) {
        matches.add(new Match(route));
      }
    }
    if (matches.isEmpty()) {
      return MatchResult.notFound();
    }

    Set<HttpMethod> allowed = EnumSet.noneOf(HttpMethod.class);
    for (Match match : matches) {
      allowed.add(match.route().method());
    }
    if (allowed.contains(HttpMethod.GET)) {
      allowed.add(HttpMethod.HEAD);
    }
    allowed.add(HttpMethod.OPTIONS);

    Match winner = null;
    if (method == HttpMethod.HEAD) {
      winner = bestForMethod(matches, HttpMethod.HEAD);
      if (winner == null) {
        winner = bestForMethod(matches, HttpMethod.GET);
      }
    } else {
      winner = bestForMethod(matches, method);
    }

    if (winner == null) {
      return MatchResult.methodNotAllowed(EnumSet.copyOf(allowed));
    }
    return MatchResult.matched(
        winner.route().definition().routeId(), buildParams(winner.route(), path.decodedSegments()));
  }

  private static Match bestForMethod(List<Match> matches, HttpMethod method) {
    Match best = null;
    for (Match candidate : matches) {
      if (candidate.route().method() != method) {
        continue;
      }
      if (best == null || compare(candidate.route(), best.route()) > 0) {
        best = candidate;
      }
    }
    return best;
  }

  private static int compare(CompiledRoute left, CompiledRoute right) {
    for (int i = 0; i < left.segments().size(); i++) {
      boolean leftStatic = !left.segments().get(i).variable();
      boolean rightStatic = !right.segments().get(i).variable();
      if (leftStatic != rightStatic) {
        return leftStatic ? 1 : -1;
      }
    }
    return 0;
  }

  private static boolean matchesPath(CompiledRoute route, String[] rawSegments) {
    for (int i = 0; i < rawSegments.length; i++) {
      Segment segment = route.segments().get(i);
      if (!segment.variable() && !segment.text().equals(rawSegments[i])) {
        return false;
      }
    }
    return true;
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

  private record Match(CompiledRoute route) {}
}
