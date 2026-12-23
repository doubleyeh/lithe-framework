package io.lithe.data.orm;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.description.modifier.Visibility;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.bytebuddy.implementation.MethodDelegation;
import net.bytebuddy.matcher.ElementMatchers;

/** Creates ByteBuddy subclasses used as lazy to-one entity proxies. */
final class LazyProxyFactory {

  private static final String FIELD_NAME = "__litheLazyState";
  private static final Map<Class<?>, Class<?>> PROXY_TYPES = new ConcurrentHashMap<>();

  private LazyProxyFactory() {}

  static Object create(Class<?> entityType, LazyToOneState state) {
    Objects.requireNonNull(entityType, "entityType");
    if (java.lang.reflect.Modifier.isFinal(entityType.getModifiers())) {
      throw new io.lithe.data.PersistenceException(
          "cannot create LAZY to-one proxy for final entity type: " + entityType.getName());
    }
    Class<?> proxyType = PROXY_TYPES.computeIfAbsent(entityType, LazyProxyFactory::defineProxyType);
    try {
      Object proxy = proxyType.getDeclaredConstructor().newInstance();
      if (state != null) attach(proxy, state);
      return proxy;
    } catch (ReflectiveOperationException ex) {
      throw new io.lithe.data.PersistenceException(
          "failed to instantiate lazy proxy for " + entityType.getName(), ex);
    }
  }

  static void attach(Object proxy, LazyToOneState state) {
    Objects.requireNonNull(proxy, "proxy");
    Objects.requireNonNull(state, "state");
    try {
      Field field = proxy.getClass().getField(FIELD_NAME);
      field.set(proxy, state);
    } catch (ReflectiveOperationException ex) {
      throw new io.lithe.data.PersistenceException("failed to attach lazy proxy state", ex);
    }
  }

  private static Class<?> defineProxyType(Class<?> entityType) {
    var unloaded =
        new ByteBuddy()
            .subclass(entityType)
            .defineField(FIELD_NAME, LazyToOneState.class, Visibility.PUBLIC)
            .method(
                ElementMatchers.isVirtual()
                    .and(ElementMatchers.not(ElementMatchers.isDeclaredBy(Object.class)))
                    .and(ElementMatchers.not(ElementMatchers.isFinal())))
            .intercept(MethodDelegation.to(LazyProxyInterceptor.class))
            .make();
    return unloaded
        .load(entityType.getClassLoader(), ClassLoadingStrategy.Default.INJECTION)
        .getLoaded();
  }
}
