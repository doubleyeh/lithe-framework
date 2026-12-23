package io.lithe.http;

/** Factory contract for HTTP runtimes; provider instances are stateless and reusable. */
public interface HttpServerProvider {

  /**
   * Creates a runtime instance. The runtime is not started until {@link HttpServer#start()}.
   *
   * @param config runtime configuration
   * @param handler transport-level handler
   * @return new server instance
   * @throws LitheHttpException when runtime resources cannot be created
   */
  HttpServer create(HttpServerConfig config, HttpHandler handler) throws LitheHttpException;
}
