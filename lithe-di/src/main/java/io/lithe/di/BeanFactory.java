package io.lithe.di;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Dependency injection container contract with explicit definitions and type-safe lookup. */
public interface BeanFactory {

  <T> T getBean(Class<T> type) throws LitheBeanException;

  <T> T getBean(Class<T> type, String qualifier) throws LitheBeanException;

  Object getBean(Type type) throws LitheBeanException;

  <T> T getBean(TypeRef<T> typeRef) throws LitheBeanException;

  Object getBean(String name) throws LitheBeanException;

  <T> Optional<T> getBeanOptional(Class<T> type) throws LitheBeanException;

  <T> List<T> getBeans(Class<T> type) throws LitheBeanException;

  <T> Map<String, T> getBeansMap(Class<T> type) throws LitheBeanException;

  <T> Provider<T> getProvider(Class<T> type) throws LitheBeanException;

  boolean containsBean(Class<?> type);

  boolean containsBean(String name);
}
