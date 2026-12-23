package io.lithe.aot;

import io.lithe.di.BeanDefinition;

/** Generated provider of a compile-time BeanDefinition. */
@FunctionalInterface
public interface AotBeanDefinitionProvider {
  BeanDefinition<?> definition();
}
