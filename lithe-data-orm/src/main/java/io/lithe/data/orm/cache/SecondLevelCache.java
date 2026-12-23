package io.lithe.data.orm.cache;

import java.util.Optional;

/** Shared second-level cache SPI; values must be detached templates, never shared live entities. */
public interface SecondLevelCache {
  Optional<Object> get(Class<?> entityType, Object id);

  void put(Class<?> entityType, Object id, Object detachedEntity);

  void evict(Class<?> entityType, Object id);

  void evict(Class<?> entityType);

  void clear();
}
