package io.lithe.data.orm;

/** Work executed inside a transaction-bound EntityManager scope. */
@FunctionalInterface
public interface EntityManagerCallback<T> {
  T execute(EntityManager entityManager) throws Exception;
}
