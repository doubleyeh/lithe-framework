package io.lithe.core;

import io.lithe.di.BeanDefinition;
import io.lithe.di.BeanFactory;

/** Application-level context owning lifecycle orchestration and the underlying bean factory. */
public interface ApplicationContext extends ApplicationLifecycle {

  BeanFactory beanFactory();

  /** Registers a bean definition before startup. */
  void register(BeanDefinition<?> definition);
}
