package io.lithe.data.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.DataAccess;
import io.lithe.data.DataTransaction;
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

/** Verifies that a savepoint rollback restores the PersistenceContext to its saved state. */
class NestedSavepointConsistencyTest {

  @Entity
  @Table(name = "sp_items")
  public static class Item {
    @Id Long id;
    String name;
    int version;
  }

  private static final class FakeContext implements TransactionContext {
    final Map<Class<?>, Object> resources = new LinkedHashMap<>();
    final List<TransactionSynchronization> synchronizations = new ArrayList<>();

    @Override
    public boolean isReadOnly() {
      return false;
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

    Object savepoint(String name) {
      Map<TransactionSynchronization, Object> tokens = new LinkedHashMap<>();
      for (TransactionSynchronization s : synchronizations) {
        tokens.put(s, s.beforeSavepoint(name));
      }
      return tokens;
    }

    @SuppressWarnings("unchecked")
    void rollback(String name, Object token) {
      for (Map.Entry<TransactionSynchronization, Object> e :
          ((Map<TransactionSynchronization, Object>) token).entrySet()) {
        e.getKey().afterSavepointRollback(name, e.getValue(), false);
      }
    }
  }

  private static final class FakeAccess implements DataAccess {
    final FakeContext context = new FakeContext();
    final List<String> executed = new ArrayList<>();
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
                          || method.getName().startsWith("update")
                          || method.getName().startsWith("delete"))) {
                    executed.add(statement);
                  }
                  Class<?> r = method.getReturnType();
                  if (r == Optional.class) return Optional.empty();
                  if (r == List.class) return List.of();
                  if (r == Stream.class) return Stream.empty();
                  if (r == boolean.class) return false;
                  if (r == int.class) return 1;
                  if (r == long.class) return 0L;
                  if (r == int[].class) return new int[0];
                  if (r == SqlOperations.class) return proxy;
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
      return Optional.of(context);
    }

    @Override
    public void close() {}
  }

  private static Item item(long id, String name) {
    Item item = new Item();
    item.id = id;
    item.name = name;
    return item;
  }

  @Test
  void rollbackDetachEntitiesPersistedAfterSavepoint() {
    FakeAccess access = new FakeAccess();
    EntityManagerFactory factory =
        EntityManagerFactory.builder(access, MySqlDialect.INSTANCE).build();
    EntityManager em = factory.currentEntityManager();

    Item existing = item(1L, "before");
    em.persist(existing);
    em.flush();
    access.executed.clear();

    Object token = access.context.savepoint("sp1");
    Item added = item(2L, "after");
    em.persist(added);
    assertTrue(em.contains(added));

    access.context.rollback("sp1", token);
    assertFalse(em.contains(added), "entity persisted after savepoint must be detached");
    assertTrue(em.contains(existing), "entity from before savepoint must stay managed");
  }

  @Test
  void rollbackRestoresModifiedEntityStateAndSnapshot() {
    FakeAccess access = new FakeAccess();
    EntityManagerFactory factory =
        EntityManagerFactory.builder(access, MySqlDialect.INSTANCE).build();
    EntityManager em = factory.currentEntityManager();

    Item managed = item(1L, "original");
    em.persist(managed);
    em.flush();
    access.executed.clear();

    Object token = access.context.savepoint("sp2");
    managed.name = "mutated";
    managed.version = 9;
    em.flush(); // dirty update was applied to the (rolled-back) database
    assertTrue(access.executed.stream().anyMatch(s -> s.startsWith("UPDATE")));

    access.context.rollback("sp2", token);
    assertEquals("original", managed.name, "field values must be restored");
    assertEquals(0, managed.version, "version must be restored");
    access.executed.clear();
    em.flush();
    assertTrue(access.executed.isEmpty(), "restored entity must not be dirty any more");
  }

  @Test
  void rollbackRestoresRemovedEntityToManaged() {
    FakeAccess access = new FakeAccess();
    EntityManagerFactory factory =
        EntityManagerFactory.builder(access, MySqlDialect.INSTANCE).build();
    EntityManager em = factory.currentEntityManager();

    Item managed = item(1L, "keep");
    em.persist(managed);
    em.flush();
    access.executed.clear();

    Object token = access.context.savepoint("sp3");
    em.remove(managed);
    assertFalse(em.contains(managed));

    access.context.rollback("sp3", token);
    assertTrue(em.contains(managed), "removed entity must be managed again after rollback");
    assertSame(managed, em.find(Item.class, 1L));
  }

  @Test
  void savepointReleasesCleanly() {
    FakeAccess access = new FakeAccess();
    EntityManagerFactory factory =
        EntityManagerFactory.builder(access, MySqlDialect.INSTANCE).build();
    EntityManager em = factory.currentEntityManager();
    Item managed = item(1L, "x");
    em.persist(managed);
    em.flush();
    Object token = access.context.savepoint("sp4");
    for (TransactionSynchronization s : access.context.synchronizations) {
      s.afterSavepointRelease("sp4", ((Map<TransactionSynchronization, Object>) token).get(s));
    }
    assertTrue(em.contains(managed));
    assertEquals("x", managed.name, "releasing a savepoint must not alter state");
  }
}
