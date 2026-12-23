package io.lithe.router;

import io.lithe.common.HttpMethod;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;

/** Immutable result of matching an HTTP method and raw path against the route table. */
public final class MatchResult {

  /** Match outcome kind. */
  public enum Kind {
    MATCHED,
    METHOD_NOT_ALLOWED,
    NOT_FOUND
  }

  private static final PathParams EMPTY_PARAMS = new SimplePathParams(new String[0], new String[0]);
  private static final MatchResult NOT_FOUND =
      new MatchResult(Kind.NOT_FOUND, null, EMPTY_PARAMS, Set.of());

  private final Kind kind;
  private final String routeId;
  private final PathParams pathParams;
  private final Set<HttpMethod> allowedMethods;

  MatchResult(Kind kind, String routeId, PathParams pathParams, Set<HttpMethod> allowedMethods) {
    this.kind = Objects.requireNonNull(kind, "kind");
    this.routeId = routeId;
    this.pathParams = Objects.requireNonNull(pathParams, "pathParams");
    this.allowedMethods =
        Collections.unmodifiableSet(Objects.requireNonNull(allowedMethods, "allowedMethods"));
  }

  static MatchResult notFound() {
    return NOT_FOUND;
  }

  static MatchResult matched(String routeId, PathParams pathParams) {
    return new MatchResult(Kind.MATCHED, routeId, pathParams, Set.of());
  }

  static MatchResult methodNotAllowed(Set<HttpMethod> allowedMethods) {
    return new MatchResult(Kind.METHOD_NOT_ALLOWED, null, EMPTY_PARAMS, allowedMethods);
  }

  public Kind kind() {
    return kind;
  }

  /** Returns matched route id, or null for non-matched results. */
  public String routeId() {
    return routeId;
  }

  public PathParams pathParams() {
    return pathParams;
  }

  public Set<HttpMethod> allowedMethods() {
    return allowedMethods;
  }
}
