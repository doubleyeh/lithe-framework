package io.lithe.web;

/** Cross-cutting request middleware. */
@FunctionalInterface
public interface Middleware {

  /**
   * Applies middleware logic around the remaining chain.
   *
   * @param request request context
   * @param response response context
   * @param next next chain handle, may be called at most once
   * @throws Exception any failure
   */
  void apply(RequestContext request, ResponseContext response, Next next) throws Exception;
}
