package io.lithe.http;

/** Transport-level request handler invoked by an HTTP Runtime adapter. */
@FunctionalInterface
public interface HttpHandler {

  /**
   * Handles one request.
   *
   * @param request transport-neutral request, valid only during this invocation
   * @param response transport-neutral response, valid only during this invocation
   * @throws Exception any failure; the adapter aborts the exchange if uncaught
   */
  void handle(HttpRequest request, HttpResponse response) throws Exception;
}
