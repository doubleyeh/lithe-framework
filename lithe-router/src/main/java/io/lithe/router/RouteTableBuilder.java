package io.lithe.router;

import io.lithe.common.HttpMethod;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Builds and freezes an immutable route table with deterministic validation. */
public final class RouteTableBuilder {

  private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

  private final List<RouteDefinition> definitions = new ArrayList<>();
  private boolean built;

  public RouteTableBuilder add(RouteDefinition definition) {
    Objects.requireNonNull(definition, "definition");
    if (built) {
      throw new IllegalStateException("route table builder is already frozen");
    }
    definitions.add(definition);
    return this;
  }

  public int routeCount() {
    return definitions.size();
  }

  /**
   * Validates definitions, detects duplicate route ids and same-method structural conflicts, and
   * freezes the table.
   */
  public Router build() {
    if (built) {
      throw new IllegalStateException("route table builder is already frozen");
    }
    Set<String> routeIds = new HashSet<>();
    Map<HttpMethod, Map<String, RouteDefinition>> shapes = new EnumMap<>(HttpMethod.class);
    List<CompiledRoute> compiled = new ArrayList<>(definitions.size());

    for (RouteDefinition definition : definitions) {
      if (!routeIds.add(definition.routeId())) {
        throw new LitheRouterException(
            LitheRouterException.Reason.DUPLICATE_ROUTE_ID,
            "duplicate route id: " + definition.routeId());
      }
      CompiledRoute route = compile(definition);
      Map<String, RouteDefinition> methodShapes =
          shapes.computeIfAbsent(definition.method(), unused -> new LinkedHashMap<>());
      RouteDefinition existing = methodShapes.putIfAbsent(route.shapeKey(), definition);
      if (existing != null) {
        throw new LitheRouterException(
            LitheRouterException.Reason.ROUTE_CONFLICT,
            "route conflict for method "
                + definition.method()
                + ": "
                + existing.pattern()
                + " conflicts with "
                + definition.pattern());
      }
      compiled.add(route);
    }

    Router router = new TreeRouter(List.copyOf(compiled));
    built = true;
    return router;
  }

  private static CompiledRoute compile(RouteDefinition definition) {
    String pattern = definition.pattern();
    if (!pattern.startsWith("/")) {
      throw invalidPattern(definition, "pattern must start with '/'");
    }
    String[] segments = PathParser.split(pattern);
    List<Segment> parsed = new ArrayList<>(segments.length);
    Set<String> variableNames = new HashSet<>();
    StringBuilder shape = new StringBuilder();
    for (String segment : segments) {
      if (segment.isEmpty()) {
        throw invalidPattern(definition, "empty path segment is not allowed");
      }
      boolean hasBrace = segment.indexOf('{') >= 0 || segment.indexOf('}') >= 0;
      if (hasBrace) {
        if (!segment.startsWith("{")
            || !segment.endsWith("}")
            || segment.indexOf('{', 1) >= 0
            || segment.indexOf('}', 0) != segment.length() - 1) {
          throw invalidPattern(definition, "invalid variable segment: " + segment);
        }
        String name = segment.substring(1, segment.length() - 1);
        if (!IDENTIFIER.matcher(name).matches()) {
          throw invalidPattern(definition, "invalid variable name: " + name);
        }
        if (!variableNames.add(name)) {
          throw invalidPattern(definition, "duplicate variable name: " + name);
        }
        parsed.add(new Segment(true, name));
        shape.append("/V");
      } else {
        parsed.add(new Segment(false, segment));
        shape.append("/S:").append(segment);
      }
    }
    return new CompiledRoute(definition, definition.method(), parsed, shape.toString());
  }

  private static LitheRouterException invalidPattern(RouteDefinition definition, String reason) {
    return new LitheRouterException(
        LitheRouterException.Reason.INVALID_PATTERN,
        "invalid route pattern '" + definition.pattern() + "': " + reason);
  }
}
