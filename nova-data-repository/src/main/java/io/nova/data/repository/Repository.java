package io.nova.data.repository;

import io.nova.data.query.PageRequest;
import io.nova.data.query.PageResult;
import java.util.List;
import java.util.Optional;

/**
 * Generic repository contract bound to the calling EntityManager transaction/PersistenceContext.
 */
public interface Repository<T, ID> {
  Optional<T> findById(ID id);

  List<T> findAll();

  PageResult<T> findAll(PageRequest request);

  T save(T entity);

  List<T> saveAll(Iterable<T> entities);

  void deleteById(ID id);

  void delete(T entity);

  long count();

  boolean existsById(ID id);
}
