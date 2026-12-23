package io.lithe.starter;

import io.lithe.config.Config;
import io.lithe.core.ApplicationContext;
import io.lithe.core.ApplicationState;
import java.time.Duration;
import java.util.Objects;

final class ApplicationImpl implements Application {

  private final ApplicationContext context;
  private final HttpServerComponent httpServer;
  private final Config config;

  ApplicationImpl(ApplicationContext context, HttpServerComponent httpServer, Config config) {
    this.context = Objects.requireNonNull(context, "context");
    this.httpServer = Objects.requireNonNull(httpServer, "httpServer");
    this.config = Objects.requireNonNull(config, "config");
  }

  @Override
  public void start() {
    context.start();
  }

  @Override
  public void stop() {
    context.stop();
  }

  @Override
  public void stop(Duration timeout) {
    context.stop(timeout);
  }

  @Override
  public ApplicationState state() {
    return context.state();
  }

  @Override
  public ApplicationContext context() {
    return context;
  }

  @Override
  public Config config() {
    return config;
  }

  @Override
  public int port() {
    return httpServer.port();
  }
}
