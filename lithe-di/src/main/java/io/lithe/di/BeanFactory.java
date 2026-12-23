package io.lithe.di;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Dependency injection container contract with explicit definitions and type-safe lookup. */
public interface BeanFactory {

  <T> T getBean(Class<T> type) throws NovaBeanException;

  <T> T getBean(Class<T> type, String qualifier) throws NovaBeanException;

  Object getBean(Type type) throws NovaBeanException;

  <T> T getBean(TypeRef<T> typeRef) throws NovaBeanException;

  Object getBean(String name) throws NovaBeanException;

  <T> Optional<T> getBeanOptional(Class<T> type) throws NovaBeanException;

  <T> List<T> getBeans(Class<T> type) throws NovaBeanException;

  <T> Map<String, T> getBeansMap(Class<T> type) throws NovaBeanException;

  <T> Provider<T> getProvider(Class<T> type) throws NovaBeanException;

  boolean containsBean(Class<?> type);

  boolean containsBean(String name);
}
