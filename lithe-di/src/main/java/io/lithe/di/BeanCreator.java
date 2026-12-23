package io.lithe.di;

/** Programmatic factory for beans that cannot use constructor injection directly. */
@FunctionalInterface
public interface BeanCreator<T> {
  T create(BeanFactory beanFactory) throws Exception;
}
