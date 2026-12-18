package io.nova.http.jdk;

import io.nova.http.HttpHandler;
import io.nova.http.HttpServer;
import io.nova.http.HttpServerConfig;
import io.nova.http.HttpServerProvider;
import java.util.Objects;

/** JDK HttpServer backed HTTP runtime provider. */
public final class JdkHttpServerProvider implements HttpServerProvider {

  public JdkHttpServerProvider() {}

  @Override
  public HttpServer create(HttpServerConfig config, HttpHandler handler) {
    Objects.requireNonNull(config, "config");
    Objects.requireNonNull(handler, "handler");
    return new JdkHttpServer(config, handler);
  }
}
