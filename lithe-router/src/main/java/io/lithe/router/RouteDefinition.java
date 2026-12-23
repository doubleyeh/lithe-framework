package io.lithe.router;

import io.lithe.common.HttpMethod;
import java.util.Objects;

/** Immutable route definition consisting of HTTP method, path pattern and stable route id. */
public final class RouteDefinition {

  private final HttpMethod method;
  private final String pattern;
  private final String routeId;

  /**
   * Creates a route definition.
   *
   * @param method HTTP method
   * @param pattern path pattern validated at build time
   * @param routeId non-empty unique route identifier
   */
  public RouteDefinition(HttpMethod method, String pattern, String routeId) {
    this.method = Objects.requireNonNull(method, "method");
    this.pattern = Objects.requireNonNull(pattern, "pattern");
    if (routeId == null || routeId.isEmpty()) {
      throw new IllegalArgumentException("routeId must be non-empty");
    }
    this.routeId = routeId;
  }

  public HttpMethod method() {
    return method;
  }

  public String pattern() {
    return pattern;
  }

  public String routeId() {
    return routeId;
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (!(other instanceof RouteDefinition that)) {
      return false;
    }
    return method == that.method && pattern.equals(that.pattern) && routeId.equals(that.routeId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(method, pattern, routeId);
  }

  @Override
  public String toString() {
    return method + " " + pattern + " [" + routeId + "]";
  }
}
