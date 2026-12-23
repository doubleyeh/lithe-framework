package io.lithe.data.repository;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.PersistenceException;
import io.lithe.data.orm.EntityManager;
import io.lithe.data.orm.EntityState;
import io.lithe.data.orm.OrmQuery;
import io.lithe.data.query.PageRequest;
import io.lithe.data.query.PageResult;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RepositoryEdgeTest {

  static final class FakeEm {
    List<String> calls = new ArrayList<>();
    boolean contains = true;
    EntityState state = EntityState.NEW;
    Object toFind = new Object();
    List<Object> results = new ArrayList<>();
    long count = 0;

    EntityManager proxy() {
      return (EntityManager)
          Proxy.newProxyInstance(
              RepositoryEdgeTest.class.getClassLoader(),
              new Class<?>[] {EntityManager.class},
              (p, m, a) -> {
                calls.add(m.getName());
                return switch (m.getName()) {
                  case "find" -> toFind;
                  case "persist" -> {
                    calls.add("persisted");
                    yield null;
                  }
                  case "merge" -> "merged";
                  case "remove" -> null;
                  case "state" -> state;
                  case "contains" -> contains;
                  case "createQuery" -> query();
                  default -> null;
                };
              });
    }

    @SuppressWarnings("unchecked")
    OrmQuery<Object> query() {
      return (OrmQuery<Object>)
          Proxy.newProxyInstance(
              RepositoryEdgeTest.class.getClassLoader(),
              new Class<?>[] {OrmQuery.class},
              (p, m, a) ->
                  switch (m.getName()) {
                    case "limit", "offset" -> p;
                    case "getResultList" -> results;
                    case "count" -> count;
                    default -> p;
                  });
    }
  }

  @Test
  void repositoryMethodsEdgeCases() {
    assertThrows(NullPointerException.class, () -> Repositories.create(null, Object.class));
    assertThrows(NullPointerException.class, () -> Repositories.create(new FakeEm().proxy(), null));
    FakeEm em = new FakeEm();
    Repository<Object, Long> repo = Repositories.create(em.proxy(), Object.class);

    assertTrue(repo.findById(1L).isPresent());
    assertThrows(NullPointerException.class, () -> repo.findById(null));
    em.toFind = null;
    assertTrue(repo.findById(1L).isEmpty());
    assertFalse(repo.existsById(1L));

    em.count = 0;
    PageResult<Object> empty = repo.findAll(new PageRequest(1, 10));
    assertEquals(0, empty.content().size());
    assertEquals(0, empty.totalElements());
    em.count = 3;
    em.results = List.of("a", "b");
    PageResult<Object> page = repo.findAll(new PageRequest(2, 2));
    assertEquals(2, page.content().size());
    assertEquals(3, page.totalElements());
    assertThrows(NullPointerException.class, () -> repo.findAll(null));

    em.state = EntityState.NEW;
    Object saved = repo.save(new Object());
    assertNotNull(saved);
    em.state = EntityState.MANAGED;
    assertEquals("merged", repo.save(new Object()));
    assertThrows(NullPointerException.class, () -> repo.save(null));
    List<Object> all = repo.saveAll(List.of("x", "y"));
    assertEquals(2, all.size());
    assertThrows(NullPointerException.class, () -> repo.saveAll(null));

    em.toFind = null;
    assertThrows(PersistenceException.class, () -> repo.deleteById(1L));
    em.contains = false;
    assertThrows(PersistenceException.class, () -> repo.delete(new Object()));
    em.contains = true;
    assertDoesNotThrow(() -> repo.delete(new Object()));
    assertThrows(NullPointerException.class, () -> repo.delete(null));
  }
}
