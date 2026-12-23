package io.lithe.data.orm;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.DataAccess;
import io.lithe.data.DataTransaction;
import io.lithe.data.PersistenceException;
import io.lithe.data.SqlOperations;
import io.lithe.data.TransactionContext;
import io.lithe.data.TransactionSynchronization;
import io.lithe.data.dialect.mysql.MySqlDialect;
import io.lithe.data.orm.annotation.Entity;
import io.lithe.data.orm.annotation.Id;
import io.lithe.data.orm.annotation.Table;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class OrmTransactionBindingTest {

  @Entity
  @Table(name = "tx_bound_items")
  public static class TxItem {
    @Id Long id;
    String name;
  }

  private static final class FakeContext implements TransactionContext {
    boolean readOnly;
    final Map<Class<?>, Object> resources = new LinkedHashMap<>();
    final List<TransactionSynchronization> synchronizations = new ArrayList<>();

    @Override
    public boolean isReadOnly() {
      return readOnly;
    }

    @Override
    public <T> Optional<T> getResource(Class<T> type) {
      return Optional.ofNullable(type.cast(resources.get(type)));
    }

    @Override
    public <T> void setResource(Class<T> type, T resource) {
      resources.put(type, resource);
    }

    @Override
    public void registerSynchronization(TransactionSynchronization synchronization) {
      synchronizations.add(synchronization);
    }

    void beforeCommit() {
      for (TransactionSynchronization synchronization : List.copyOf(synchronizations)) {
        synchronization.beforeCommit(readOnly);
      }
    }

    void afterCompletion(boolean committed) {
      for (TransactionSynchronization synchronization : List.copyOf(synchronizations)) {
        synchronization.afterCompletion(committed);
      }
    }
  }

  private static final class FakeAccess implements DataAccess {
    FakeContext context;
    final List<String> executedSql = new ArrayList<>();

    private final SqlOperations sql =
        (SqlOperations)
            Proxy.newProxyInstance(
                SqlOperations.class.getClassLoader(),
                new Class<?>[] {SqlOperations.class},
                (proxy, method, args) -> {
                  if (args != null
                      && args.length > 0
                      && args[0] instanceof String statement
                      && (method.getName().startsWith("insert")
                          || method.getName().startsWith("update"))) {
                    executedSql.add(statement);
                  }
                  Class<?> returnType = method.getReturnType();
                  if (returnType == Optional.class) return Optional.empty();
                  if (returnType == List.class) return List.of();
                  if (returnType == Stream.class) return Stream.empty();
                  if (returnType == boolean.class) return false;
                  if (returnType == int.class) return 1;
                  if (returnType == long.class) return 0L;
                  if (returnType == int[].class) return new int[0];
                  if (returnType == SqlOperations.class) return proxy;
                  return null;
                });

    @Override
    public SqlOperations sql() {
      return sql;
    }

    @Override
    public DataTransaction transaction() {
      throw new UnsupportedOperationException();
    }

    @Override
    public Optional<TransactionContext> currentTransaction() {
      return Optional.ofNullable(context);
    }

    @Override
    public void close() {}
  }

  @Test
  void bindsEntityManagerToCurrentTransactionFlushesAndCloses() {
    FakeAccess access = new FakeAccess();
    EntityManagerFactory factory =
        EntityManagerFactory.builder(access, MySqlDialect.INSTANCE).build();
    assertThrows(PersistenceException.class, factory::currentEntityManager);
    assertTrue(factory.currentEntityManagerIfPresent().isEmpty());

    FakeContext context = new FakeContext();
    access.context = context;
    EntityManager first = factory.currentEntityManager();
    EntityManager second = factory.currentEntityManager();
    assertSame(first, second);
    assertSame(first, factory.currentEntityManagerIfPresent().orElseThrow());
    assertSame(first, context.getResource(EntityManager.class).orElseThrow());
    assertSame(
        first,
        access.currentTransaction().orElseThrow().getResource(EntityManager.class).orElseThrow());

    TxItem item = new TxItem();
    item.id = 1L;
    item.name = "bound";
    first.persist(item);
    assertTrue(access.executedSql.isEmpty());
    context.beforeCommit();
    assertFalse(access.executedSql.isEmpty());
    int executedBeforeCompletion = access.executedSql.size();
    context.afterCompletion(true);
    assertThrows(PersistenceException.class, () -> first.find(TxItem.class, 1L));
    assertThrows(PersistenceException.class, first::flush);
    assertTrue(executedBeforeCompletion >= 1);
  }

  @Test
  void manualFlushModeDoesNotFlushBeforeCommit() {
    FakeAccess access = new FakeAccess();
    access.context = new FakeContext();
    EntityManagerFactory factory =
        EntityManagerFactory.builder(access, MySqlDialect.INSTANCE).build();
    EntityManager entityManager = factory.currentEntityManager();
    entityManager.setFlushMode(FlushMode.MANUAL);
    TxItem item = new TxItem();
    item.id = 2L;
    item.name = "manual";
    entityManager.persist(item);
    access.context.beforeCommit();
    assertTrue(access.executedSql.isEmpty());
    entityManager.flush();
    assertFalse(access.executedSql.isEmpty());
    access.context.afterCompletion(true);
  }
}
