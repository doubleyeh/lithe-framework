package io.lithe.data.repository;

import io.lithe.data.orm.EntityManager;
import io.lithe.data.orm.EntityManagerFactory;
import io.lithe.data.query.PageRequest;
import io.lithe.data.query.PageResult;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Repository that resolves the transaction-bound EntityManager for each operation. */
final class TransactionBoundRepository<T, ID> implements Repository<T, ID> {

  private final EntityManagerFactory factory;
  private final Class<T> type;

  TransactionBoundRepository(EntityManagerFactory factory, Class<T> type) {
    this.factory = Objects.requireNonNull(factory, "factory");
    this.type = Objects.requireNonNull(type, "type");
  }

  private Repository<T, ID> delegate() {
    EntityManager entityManager = factory.currentEntityManager();
    return Repositories.create(entityManager, type);
  }

  @Override
  public Optional<T> findById(ID id) {
    return delegate().findById(id);
  }

  @Override
  public List<T> findAll() {
    return delegate().findAll();
  }

  @Override
  public PageResult<T> findAll(PageRequest request) {
    return delegate().findAll(request);
  }

  @Override
  public T save(T entity) {
    return delegate().save(entity);
  }

  @Override
  public List<T> saveAll(Iterable<T> entities) {
    return delegate().saveAll(entities);
  }

  @Override
  public void deleteById(ID id) {
    delegate().deleteById(id);
  }

  @Override
  public void delete(T entity) {
    delegate().delete(entity);
  }

  @Override
  public long count() {
    return delegate().count();
  }

  @Override
  public boolean existsById(ID id) {
    return delegate().existsById(id);
  }
}
