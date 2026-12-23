package io.lithe.aot;

import io.lithe.di.BeanFactory;
import io.lithe.router.RouteDefinition;
import io.lithe.web.Handler;
import java.util.function.BiConsumer;

/** Generated compile-time route registrar. */
@FunctionalInterface
public interface AotRouteRegistrar {

  void register(BiConsumer<RouteDefinition, Handler> routeRegistrar, BeanFactory beanFactory);
}
