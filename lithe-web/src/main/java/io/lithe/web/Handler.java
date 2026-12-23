package io.lithe.web;

/** Web request handler. */
@FunctionalInterface
public interface Handler {

  /**
   * Handles a matched request.
   *
   * @param request request context valid for this invocation
   * @param response response context valid for this invocation
   * @throws Exception any handler failure
   */
  void handle(RequestContext request, ResponseContext response) throws Exception;
}
