package io.lithe.data.repository;

import io.lithe.data.orm.EntityManager;
import io.lithe.data.orm.EntityManagerFactory;
import java.util.Objects;

/** Factory for EntityManager-bound repositories. */
public final class Repositories {
  private Repositories() {}

  public static <T, ID> Repository<T, ID> create(EntityManager entityManager, Class<T> type) {
    return new SimpleRepository<>(
        Objects.requireNonNull(entityManager, "entityManager"),
        Objects.requireNonNull(type, "type"));
  }

  /** Creates a repository that resolves the current transaction-bound EntityManager per call. */
  public static <T, ID> Repository<T, ID> transactional(
      EntityManagerFactory entityManagerFactory, Class<T> type) {
    return new TransactionBoundRepository<>(entityManagerFactory, type);
  }
}
