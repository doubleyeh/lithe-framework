package io.lithe.data.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.DataAccess;
import io.lithe.data.LazyInitializationException;
import io.lithe.data.PersistenceException;
import io.lithe.data.SqlOperations;
import io.lithe.data.dialect.mysql.MySqlDialect;
import io.lithe.data.orm.annotation.CascadeType;
import io.lithe.data.orm.annotation.Entity;
import io.lithe.data.orm.annotation.Id;
import io.lithe.data.orm.annotation.JoinColumn;
import io.lithe.data.orm.annotation.JoinTable;
import io.lithe.data.orm.annotation.ManyToMany;
import io.lithe.data.orm.annotation.ManyToOne;
import io.lithe.data.orm.annotation.OneToMany;
import io.lithe.data.orm.annotation.Table;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class OrmUnitTest {

  @Entity
  @Table(name = "unit_refs")
  public static class RefEntity {
    @Id Long id;
    String name;

    public String getName() {
      return name;
    }
  }

  @Entity
  @Table(name = "unit_parents")
  public static class UnitParent {
    @Id Long id;
    String name;

    @ManyToOne
    @JoinColumn(name = "plain_child_id")
    UnitChild plainChild;

    @ManyToOne(cascade = CascadeType.PERSIST)
    @JoinColumn(name = "cascade_child_id")
    UnitChild cascadeChild;
  }

  @Entity
  @Table(name = "unit_children")
  public static class UnitChild {
    @Id Long id;
    String name;
  }

  @Entity
  @Table(name = "unit_cycles_parent")
  public static class CycleParent {
    @Id Long id;

    @OneToMany(mappedBy = "parent", cascade = CascadeType.PERSIST)
    List<CycleChild> children = new ArrayList<>();
  }

  @Entity
  @Table(name = "unit_cycles_child")
  public static class CycleChild {
    @Id Long id;

    @ManyToOne(cascade = CascadeType.PERSIST)
    @JoinColumn(name = "parent_id")
    CycleParent parent;
  }

  @Entity
  @Table(name = "unit_owners")
  public static class UnitOwner {
    @Id Long id;

    @ManyToMany
    @JoinTable(name = "unit_owner_tags", joinColumn = "owner_id", inverseJoinColumn = "tag_id")
    List<UnitTag> tags = new ArrayList<>();
  }

  @Entity
  @Table(name = "unit_tags")
  public static class UnitTag {
    @Id Long id;
  }

  private final AtomicInteger sqlCalls = new AtomicInteger();
  private final List<String> executedSql = new CopyOnWriteArrayList<>();

  private SqlOperations fakeSql() {
    return (SqlOperations)
        Proxy.newProxyInstance(
            SqlOperations.class.getClassLoader(),
            new Class<?>[] {SqlOperations.class},
            (proxy, method, args) -> {
              sqlCalls.incrementAndGet();
              if (args != null && args.length > 0 && args[0] instanceof String sql) {
                if (method.getName().startsWith("update")
                    || method.getName().startsWith("insert")) {
                  executedSql.add(sql);
                }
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
              if (returnType == void.class) return null;
              return null;
            });
  }

  private EntityManagerFactory factory() {
    DataAccess dataAccess =
        (DataAccess)
            Proxy.newProxyInstance(
                DataAccess.class.getClassLoader(),
                new Class<?>[] {DataAccess.class},
                (proxy, method, args) -> null);
    return EntityManagerFactory.builder(dataAccess, MySqlDialect.INSTANCE).build();
  }

  @Test
  void getReferenceIsLazyAndFailsAfterContextCloseWithoutSql() {
    EntityManagerFactory emf = factory();
    EntityManager em = emf.createEntityManager(fakeSql());
    RefEntity reference = em.getReference(RefEntity.class, 7L);
    assertEquals(0, sqlCalls.get(), "getReference must not execute SQL");
    assertTrue(em.contains(reference));
    assertThrows(PersistenceException.class, reference::getName);
    assertEquals(1, sqlCalls.get(), "first access must initialize once");
    em.close();

    EntityManager second = emf.createEntityManager(fakeSql());
    RefEntity detachedReference = second.getReference(RefEntity.class, 8L);
    second.close();
    assertThrows(LazyInitializationException.class, detachedReference::getName);
    assertEquals(1, sqlCalls.get(), "closed context must throw before SQL");
  }

  @Test
  void getReferenceReturnsAlreadyManagedAssignedEntityWithoutSql() {
    EntityManager em = factory().createEntityManager(fakeSql());
    RefEntity entity = new RefEntity();
    entity.id = 5L;
    entity.name = "managed";
    em.persist(entity);
    assertSame(entity, em.getReference(RefEntity.class, 5L));
    assertEquals(0, sqlCalls.get());
  }

  @Test
  void cascadePersistHonorsConfigurationAndBreaksCycles() {
    EntityManager em = factory().createEntityManager(fakeSql());
    SimpleEntityManager manager = (SimpleEntityManager) em;
    UnitChild plain = new UnitChild();
    plain.id = 1L;
    UnitChild configured = new UnitChild();
    configured.id = 2L;
    UnitParent parent = new UnitParent();
    parent.id = 10L;
    parent.plainChild = plain;
    parent.cascadeChild = configured;
    em.persist(parent);
    assertEquals(2, manager.persistenceContext().managedCount());
    assertTrue(manager.contains(parent));
    assertTrue(manager.contains(configured));
    assertTrue(!manager.contains(plain), "unconfigured relation must not cascade PERSIST");

    CycleParent cycleParent = new CycleParent();
    cycleParent.id = 20L;
    CycleChild child = new CycleChild();
    child.id = 21L;
    child.parent = cycleParent;
    cycleParent.children.add(child);
    em.persist(cycleParent);
    assertTrue(manager.contains(cycleParent));
    assertTrue(manager.contains(child));
    assertEquals(4, manager.persistenceContext().managedCount());
  }

  @Test
  void manyToManyDedupAndJoinCleanupAreExecutedWithoutDatabase() {
    EntityManager em = factory().createEntityManager(fakeSql());
    SimpleEntityManager manager = (SimpleEntityManager) em;
    UnitOwner owner = new UnitOwner();
    owner.id = 1L;
    UnitTag tag = new UnitTag();
    tag.id = 2L;
    owner.tags.add(tag);
    owner.tags.add(tag);
    em.persist(owner);
    em.persist(tag);
    em.flush();
    long joinInserts =
        executedSql.stream()
            .filter(sql -> sql.toLowerCase().contains("insert into `unit_owner_tags`"))
            .count();
    assertEquals(1, joinInserts, "duplicate owning entries must insert one join row");

    executedSql.clear();
    em.remove(tag);
    em.flush();
    long joinDeletes =
        executedSql.stream()
            .filter(
                sql ->
                    sql.toLowerCase().contains("delete from `unit_owner_tags`")
                        && sql.contains("tag_id"))
            .count();
    assertEquals(1, joinDeletes, "deleting unidirectional target must clean join table");
    assertTrue(manager.contains(owner));
  }
}
