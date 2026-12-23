package io.lithe.data.orm;

import io.lithe.data.SqlOperations;

/** ORM persistence and query entry point bound to an explicit transaction/session. */
public interface EntityManager extends AutoCloseable {

  void persist(Object entity);

  <T> T find(Class<T> type, Object id);

  <T> T find(Class<T> type, Object id, LockModeType lockMode);

  <T> T getReference(Class<T> type, Object id);

  <T> T merge(T entity);

  void remove(Object entity);

  void refresh(Object entity);

  void detach(Object entity);

  void clear();

  void flush();

  boolean contains(Object entity);

  EntityState state(Object entity);

  void lock(Object entity, LockModeType lockMode);

  <T> OrmQuery<T> createQuery(Class<T> type);

  FlushMode flushMode();

  void setFlushMode(FlushMode flushMode);

  /** SQL operations on the same transaction/session bound to this EntityManager. */
  SqlOperations sql();

  io.lithe.data.orm.metadata.EntityMetadata metadata(Class<?> type);

  /** Diagnostic counters accumulated by this EntityManager instance. */
  default OrmStatistics statistics() {
    return OrmStatistics.empty();
  }

  @Override
  void close();
}
