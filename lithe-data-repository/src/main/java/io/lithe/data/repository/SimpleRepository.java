package io.lithe.data.repository;

import io.lithe.data.PersistenceException;
import io.lithe.data.orm.EntityManager;
import io.lithe.data.orm.EntityState;
import io.lithe.data.query.PageRequest;
import io.lithe.data.query.PageResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

final class SimpleRepository<T, ID> implements Repository<T, ID> {

  private final EntityManager entityManager;
  private final Class<T> type;

  SimpleRepository(EntityManager entityManager, Class<T> type) {
    this.entityManager = Objects.requireNonNull(entityManager, "entityManager");
    this.type = Objects.requireNonNull(type, "type");
  }

  @Override
  public Optional<T> findById(ID id) {
    return Optional.ofNullable(entityManager.find(type, Objects.requireNonNull(id, "id")));
  }

  @Override
  public List<T> findAll() {
    return entityManager.createQuery(type).getResultList();
  }

  @Override
  public PageResult<T> findAll(PageRequest request) {
    Objects.requireNonNull(request, "request");
    long total = count();
    List<T> content =
        total == 0
            ? List.of()
            : entityManager
                .createQuery(type)
                .limit(request.size())
                .offset((int) Math.min(Integer.MAX_VALUE, request.offset()))
                .getResultList();
    return new PageResult<>(content, total, request.page(), request.size());
  }

  @Override
  public T save(T entity) {
    Objects.requireNonNull(entity, "entity");
    if (entityManager.state(entity) == EntityState.NEW) {
      entityManager.persist(entity);
      return entity;
    }
    return entityManager.merge(entity);
  }

  @Override
  public List<T> saveAll(Iterable<T> entities) {
    Objects.requireNonNull(entities, "entities");
    List<T> saved = new ArrayList<>();
    for (T entity : entities) saved.add(save(entity));
    return saved;
  }

  @Override
  public void deleteById(ID id) {
    T entity =
        findById(id)
            .orElseThrow(
                () ->
                    new PersistenceException(
                        "entity not found: " + type.getSimpleName() + "[" + id + "]"));
    entityManager.remove(entity);
  }

  @Override
  public void delete(T entity) {
    Objects.requireNonNull(entity, "entity");
    if (!entityManager.contains(entity)) {
      throw new PersistenceException("entity is not managed: " + type.getSimpleName());
    }
    entityManager.remove(entity);
  }

  @Override
  public long count() {
    return entityManager.createQuery(type).count();
  }

  @Override
  public boolean existsById(ID id) {
    return findById(id).isPresent();
  }
}
