package io.lithe.core;

import io.lithe.di.DefaultBeanFactory;
import java.util.Objects;

final class BeanFactoryComponent implements ApplicationComponent {

  private final DefaultBeanFactory beanFactory;

  BeanFactoryComponent(DefaultBeanFactory beanFactory) {
    this.beanFactory = Objects.requireNonNull(beanFactory, "beanFactory");
  }

  @Override
  public String name() {
    return "bean-factory";
  }

  @Override
  public void initialize() {
    beanFactory.initialize();
  }

  @Override
  public void start() {
    // Singleton beans are created during container initialization before the HTTP runtime starts.
  }

  @Override
  public void close() {
    beanFactory.close();
  }
}
