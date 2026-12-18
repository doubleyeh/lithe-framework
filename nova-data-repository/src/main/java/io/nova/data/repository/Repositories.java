package io.nova.data.repository;

import io.nova.data.orm.EntityManager;
import java.util.Objects;

/** Factory for EntityManager-bound repositories. */
public final class Repositories {
  private Repositories() {}

  public static <T, ID> Repository<T, ID> create(EntityManager entityManager, Class<T> type) {
    return new SimpleRepository<>(
        Objects.requireNonNull(entityManager, "entityManager"),
        Objects.requireNonNull(type, "type"));
  }
}
