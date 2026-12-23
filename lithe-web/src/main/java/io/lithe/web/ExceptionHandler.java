package io.lithe.web;

/** Central handler converting an exception into an HTTP response. */
@FunctionalInterface
public interface ExceptionHandler {

  /**
   * Handles an exception.
   *
   * @param exception thrown exception
   * @param request request context
   * @param response response context
   * @throws Exception when handling itself fails; framework default handling is used
   */
  void handle(Throwable exception, RequestContext request, ResponseContext response)
      throws Exception;
}
