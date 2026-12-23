package io.lithe.http.jdk;

import io.lithe.http.HttpHandler;
import io.lithe.http.HttpServer;
import io.lithe.http.HttpServerConfig;
import io.lithe.http.HttpServerProvider;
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
