package io.lithe.aot;

import io.lithe.di.BeanDefinition;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

/** Runtime loader for compile-time generated bean definitions and route registrars. */
public final class AotRegistry {

  private static final String BEANS_INDEX = "META-INF/lithe/aot/beans.index";
  private static final String ROUTES_INDEX = "META-INF/lithe/aot/routes.index";

  private final List<BeanDefinition<?>> beanDefinitions;
  private final List<AotRouteRegistrar> routeRegistrars;

  private AotRegistry(
      List<BeanDefinition<?>> beanDefinitions, List<AotRouteRegistrar> routeRegistrars) {
    this.beanDefinitions = List.copyOf(beanDefinitions);
    this.routeRegistrars = List.copyOf(routeRegistrars);
  }

  public static AotRegistry load() {
    return load(Thread.currentThread().getContextClassLoader());
  }

  public static AotRegistry load(ClassLoader classLoader) {
    ClassLoader loader = classLoader == null ? AotRegistry.class.getClassLoader() : classLoader;
    List<BeanDefinition<?>> beans = new ArrayList<>();
    for (String className : readIndex(loader, BEANS_INDEX)) {
      try {
        Class<?> type = Class.forName(className, true, loader);
        AotBeanDefinitionProvider provider =
            (AotBeanDefinitionProvider) type.getDeclaredConstructor().newInstance();
        beans.add(provider.definition());
      } catch (ReflectiveOperationException | ClassCastException ex) {
        throw new LitheAotException("failed to load generated bean provider: " + className, ex);
      }
    }
    List<AotRouteRegistrar> routes = new ArrayList<>();
    for (String className : readIndex(loader, ROUTES_INDEX)) {
      try {
        Class<?> type = Class.forName(className, true, loader);
        routes.add((AotRouteRegistrar) type.getDeclaredConstructor().newInstance());
      } catch (ReflectiveOperationException | ClassCastException ex) {
        throw new LitheAotException("failed to load generated route registrar: " + className, ex);
      }
    }
    return new AotRegistry(beans, routes);
  }

  public List<BeanDefinition<?>> beanDefinitions() {
    return beanDefinitions;
  }

  public List<AotRouteRegistrar> routeRegistrars() {
    return routeRegistrars;
  }

  private static List<String> readIndex(ClassLoader loader, String resource) {
    List<String> names = new ArrayList<>();
    try {
      Enumeration<URL> urls = loader.getResources(resource);
      while (urls.hasMoreElements()) {
        URL url = urls.nextElement();
        try (InputStream in = url.openStream();
            BufferedReader reader =
                new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
          String line;
          while ((line = reader.readLine()) != null) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !names.contains(trimmed)) {
              names.add(trimmed);
            }
          }
        }
      }
    } catch (IOException ex) {
      throw new LitheAotException("failed to read generated AOT index: " + resource, ex);
    }
    return names;
  }
}
