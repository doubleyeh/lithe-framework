package io.nova.starter;

import io.nova.core.ApplicationComponent;
import io.nova.http.HttpHandler;
import io.nova.http.HttpServer;
import io.nova.http.HttpServerConfig;
import io.nova.http.HttpServerProvider;
import java.time.Duration;
import java.util.Objects;

final class HttpServerComponent implements ApplicationComponent {

  private final HttpServerProvider provider;
  private final HttpServerConfig config;
  private final HttpHandler handler;
  private HttpServer server;

  HttpServerComponent(HttpServerProvider provider, HttpServerConfig config, HttpHandler handler) {
    this.provider = Objects.requireNonNull(provider, "provider");
    this.config = Objects.requireNonNull(config, "config");
    this.handler = Objects.requireNonNull(handler, "handler");
  }

  @Override
  public String name() {
    return "http-server";
  }

  @Override
  public void initialize() {
    server = provider.create(config, handler);
  }

  @Override
  public void start() {
    server.start();
  }

  @Override
  public void stopAccepting() {
    if (server != null) {
      server.stopAccepting();
    }
  }

  @Override
  public boolean awaitDrained(Duration timeout) {
    return server == null || server.awaitDrained(timeout);
  }

  @Override
  public void close() {
    if (server != null) {
      server.close();
    }
  }

  int port() {
    if (server == null) {
      throw new IllegalStateException("application has not been started");
    }
    return server.port();
  }
}
