package io.nova.aot;

import io.nova.di.BeanFactory;
import io.nova.router.RouteDefinition;
import io.nova.web.Handler;
import java.util.function.BiConsumer;

/** Generated compile-time route registrar. */
@FunctionalInterface
public interface AotRouteRegistrar {

  void register(BiConsumer<RouteDefinition, Handler> routeRegistrar, BeanFactory beanFactory);
}
