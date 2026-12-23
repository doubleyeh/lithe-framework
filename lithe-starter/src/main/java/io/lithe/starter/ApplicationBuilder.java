package io.lithe.starter;

import io.lithe.aot.AotRegistry;
import io.lithe.common.HttpMethod;
import io.lithe.config.Config;
import io.lithe.core.DefaultApplicationContext;
import io.lithe.di.BeanDefinition;
import io.lithe.http.HttpHandler;
import io.lithe.http.HttpServerConfig;
import io.lithe.http.HttpServerProvider;
import io.lithe.http.jdk.JdkHttpServerProvider;
import io.lithe.json.JsonCodec;
import io.lithe.json.JsonConfig;
import io.lithe.json.jackson.JacksonJsonCodec;
import io.lithe.router.RouteDefinition;
import io.lithe.router.RouteTableBuilder;
import io.lithe.router.Router;
import io.lithe.web.ExceptionHandler;
import io.lithe.web.Handler;
import io.lithe.web.Middleware;
import io.lithe.web.WebApplication;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Fluent builder assembling Router, Web, JSON and HTTP runtime components. */
public final class ApplicationBuilder {

  private final RouteTableBuilder routeTableBuilder = new RouteTableBuilder();
  private final Map<String, Handler> handlers = new LinkedHashMap<>();
  private final List<Middleware> middlewares = new ArrayList<>();
  private final List<ExceptionRegistration> exceptionHandlers = new ArrayList<>();
  private final List<BeanDefinition<?>> beanDefinitions = new ArrayList<>();
  private final List<AotRegistry> aotRegistries = new ArrayList<>();
  private HttpServerConfig httpServerConfig = HttpServerConfig.builder().build();
  private HttpServerProvider httpServerProvider;
  private JsonCodec jsonCodec;
  private Config config;
  private int routeSequence;

  ApplicationBuilder() {}

  public ApplicationBuilder route(HttpMethod method, String path, Handler handler) {
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(path, "path");
    Objects.requireNonNull(handler, "handler");
    String routeId = "route-" + routeSequence++;
    routeTableBuilder.add(new RouteDefinition(method, path, routeId));
    handlers.put(routeId, handler);
    return this;
  }

  public ApplicationBuilder route(RouteDefinition definition, Handler handler) {
    Objects.requireNonNull(definition, "definition");
    Objects.requireNonNull(handler, "handler");
    if (handlers.put(definition.routeId(), handler) != null) {
      throw new IllegalArgumentException("duplicate route id: " + definition.routeId());
    }
    routeTableBuilder.add(definition);
    return this;
  }

  public ApplicationBuilder aot(AotRegistry registry) {
    aotRegistries.add(Objects.requireNonNull(registry, "registry"));
    return this;
  }

  public ApplicationBuilder get(String path, Handler handler) {
    return route(HttpMethod.GET, path, handler);
  }

  public ApplicationBuilder post(String path, Handler handler) {
    return route(HttpMethod.POST, path, handler);
  }

  public ApplicationBuilder put(String path, Handler handler) {
    return route(HttpMethod.PUT, path, handler);
  }

  public ApplicationBuilder patch(String path, Handler handler) {
    return route(HttpMethod.PATCH, path, handler);
  }

  public ApplicationBuilder delete(String path, Handler handler) {
    return route(HttpMethod.DELETE, path, handler);
  }

  public ApplicationBuilder options(String path, Handler handler) {
    return route(HttpMethod.OPTIONS, path, handler);
  }

  public ApplicationBuilder head(String path, Handler handler) {
    return route(HttpMethod.HEAD, path, handler);
  }

  public ApplicationBuilder use(Middleware middleware) {
    middlewares.add(Objects.requireNonNull(middleware, "middleware"));
    return this;
  }

  public ApplicationBuilder exceptionHandler(
      Class<? extends Throwable> type, ExceptionHandler handler) {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(handler, "handler");
    exceptionHandlers.add(new ExceptionRegistration(type, handler));
    return this;
  }

  public ApplicationBuilder config(Config config) {
    this.config = Objects.requireNonNull(config, "config");
    return this;
  }

  public ApplicationBuilder bean(BeanDefinition<?> definition) {
    beanDefinitions.add(Objects.requireNonNull(definition, "definition"));
    return this;
  }

  public ApplicationBuilder beans(BeanDefinition<?>... definitions) {
    Objects.requireNonNull(definitions, "definitions");
    for (BeanDefinition<?> definition : definitions) {
      bean(definition);
    }
    return this;
  }

  public ApplicationBuilder httpServerConfig(HttpServerConfig config) {
    this.httpServerConfig = Objects.requireNonNull(config, "config");
    return this;
  }

  public ApplicationBuilder httpServerProvider(HttpServerProvider provider) {
    this.httpServerProvider = Objects.requireNonNull(provider, "provider");
    return this;
  }

  public ApplicationBuilder jsonCodec(JsonCodec codec) {
    this.jsonCodec = Objects.requireNonNull(codec, "codec");
    return this;
  }

  public Application build() {
    DefaultApplicationContext context =
        new DefaultApplicationContext(httpServerConfig.shutdownTimeout());
    for (BeanDefinition<?> definition : beanDefinitions) {
      context.register(definition);
    }
    Config resolvedConfig = config == null ? LitheConfig.load() : config;
    context.register(
        BeanDefinition.builder(Config.class)
            .name("lithe.config")
            .creator(beanFactory -> resolvedConfig)
            .build());
    for (AotRegistry registry : aotRegistries) {
      for (BeanDefinition<?> definition : registry.beanDefinitions()) {
        context.register(definition);
      }
      for (var registrar : registry.routeRegistrars()) {
        registrar.register(
            (definition, handler) -> route(definition, handler), context.beanFactory());
      }
    }
    Router router = routeTableBuilder.build();
    HttpServerProvider provider =
        httpServerProvider == null ? new JdkHttpServerProvider() : httpServerProvider;
    JsonCodec codec =
        jsonCodec == null ? new JacksonJsonCodec(JsonConfig.builder().build()) : jsonCodec;

    WebApplication.Builder webBuilder =
        WebApplication.builder()
            .router(router)
            .jsonCodec(codec)
            .maxRequestBodySize(httpServerConfig.maxRequestBodySize());
    for (Map.Entry<String, Handler> entry : handlers.entrySet()) {
      webBuilder.handler(entry.getKey(), entry.getValue());
    }
    for (Middleware middleware : middlewares) {
      webBuilder.middleware(middleware);
    }
    for (ExceptionRegistration registration : exceptionHandlers) {
      webBuilder.exceptionHandler(registration.type(), registration.handler());
    }
    HttpHandler webHandler = webBuilder.build();

    HttpServerComponent httpComponent =
        new HttpServerComponent(provider, httpServerConfig, webHandler);
    context.register(httpComponent);
    return new ApplicationImpl(context, httpComponent, resolvedConfig);
  }

  public Application start() {
    Application application = build();
    application.start();
    return application;
  }

  private record ExceptionRegistration(Class<? extends Throwable> type, ExceptionHandler handler) {}
}
