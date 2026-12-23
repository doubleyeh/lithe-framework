package io.lithe.router;

import io.lithe.common.HttpMethod;

/** Immutable, thread-safe route matcher. */
public interface Router {

  /**
   * Matches a request method and raw path.
   *
   * @param method HTTP method, non-null
   * @param rawPath raw request path without query, non-null
   * @return immutable match result
   * @throws NovaRouterException with {@link NovaRouterException.Reason#INVALID_PATH} when path
   *     syntax or encoding is invalid
   */
  MatchResult match(HttpMethod method, String rawPath) throws NovaRouterException;

  int routeCount();
}
