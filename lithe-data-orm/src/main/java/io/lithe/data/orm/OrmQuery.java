package io.lithe.data.orm;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Entity-based query contract (conditions, ordering, pagination, DTO projection). */
public interface OrmQuery<T> {

  OrmQuery<T> where(String property, Object value);

  OrmQuery<T> and(String property, Object value);

  OrmQuery<T> or(String property, Object value);

  OrmQuery<T> compare(String property, String operator, Object value);

  OrmQuery<T> in(String property, Collection<?> values);

  OrmQuery<T> isNull(String property);

  OrmQuery<T> orderBy(String property, boolean ascending);

  OrmQuery<T> limit(int limit);

  OrmQuery<T> offset(int offset);

  /** Eagerly loads the named association for all returned entities in batched queries. */
  OrmQuery<T> fetch(String association);

  /** Fetches an owning to-one association in the same SQL query using a LEFT JOIN. */
  OrmQuery<T> joinFetch(String association);

  List<T> getResultList();

  <R> List<R> getResultList(Class<R> dtoType);

  Optional<T> getSingleResult();

  long count();
}
