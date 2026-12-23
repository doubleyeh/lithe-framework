package io.lithe.core;

import io.lithe.di.BeanDefinition;
import io.lithe.di.BeanFactory;
import io.lithe.di.DefaultBeanFactory;
import java.time.Duration;
import java.util.Objects;

/** Default application context integrating Core lifecycle with the LITHE DI container. */
public final class DefaultApplicationContext implements ApplicationContext {

  private final DefaultApplicationLifecycle lifecycle;
  private final DefaultBeanFactory beanFactory = new DefaultBeanFactory();
  private boolean beanComponentRegistered;

  public DefaultApplicationContext(Duration shutdownTimeout) {
    this.lifecycle = new DefaultApplicationLifecycle(shutdownTimeout);
  }

  @Override
  public BeanFactory beanFactory() {
    return beanFactory;
  }

  @Override
  public void register(BeanDefinition<?> definition) {
    Objects.requireNonNull(definition, "definition");
    if (lifecycle.state() != ApplicationState.NEW) {
      throw new IllegalStateException("bean definitions must be registered before start");
    }
    beanFactory.register(definition);
  }

  @Override
  public void register(ApplicationComponent component) {
    lifecycle.register(component);
  }

  @Override
  public void register(LifecycleParticipant participant) {
    lifecycle.register(participant);
  }

  @Override
  public ApplicationState state() {
    return lifecycle.state();
  }

  @Override
  public void start() {
    synchronized (this) {
      if (!beanComponentRegistered) {
        beanComponentRegistered = true;
        lifecycle.register(new BeanFactoryComponent(beanFactory));
      }
    }
    lifecycle.start();
  }

  @Override
  public void stop() {
    lifecycle.stop();
  }

  @Override
  public void stop(Duration timeout) {
    lifecycle.stop(timeout);
  }
}
