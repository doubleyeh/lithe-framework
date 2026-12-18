package io.nova.aot;

import io.nova.di.BeanDefinition;

/** Generated provider of a compile-time BeanDefinition. */
@FunctionalInterface
public interface AotBeanDefinitionProvider {
  BeanDefinition<?> definition();
}
