package io.nova.data.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.nova.data.DataAccess;
import io.nova.data.ResultRow;
import io.nova.data.RowMapper;
import io.nova.data.SqlOperations;
import io.nova.data.dialect.mysql.MySqlDialect;
import io.nova.data.orm.annotation.Entity;
import io.nova.data.orm.annotation.Id;
import io.nova.data.orm.annotation.OneToMany;
import io.nova.data.orm.annotation.Table;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Verifies joinFetch on inverse (mappedBy) collections initializes the collection in one batch. */
class InverseJoinFetchTest {

  @Entity
  @Table(name = "jf_parents")
  public static class Parent {
    @Id Long id;
    String name;

    @OneToMany(mappedBy = "parent")
    List<Child> children = new ArrayList<>();
  }

  @Entity
  @Table(name = "jf_children")
  public static class Child {
    @Id Long id;
    String name;

    @io.nova.data.orm.annotation.ManyToOne
    @io.nova.data.orm.annotation.JoinColumn(name = "parent_id")
    Parent parent;
  }

  private static ResultRow row(Map<String, Object> values) {
    return (ResultRow)
        Proxy.newProxyInstance(
            ResultRow.class.getClassLoader(),
            new Class<?>[] {ResultRow.class},
            (p, m, a) -> {
              if (m.getName().equals("isNull")) return !values.containsKey(a[0]);
              if (m.getName().equals("get") && a.length == 2) {
                return values.get(a[0]);
              }
              if (m.getName().equals("getObject") && a.length == 1) {
                return values.get(a[0]);
              }
              if (m.getName().equals("getString")) return values.get(a[0]);
              if (m.getName().equals("getLong")) return values.get(a[0]);
              return null;
            });
  }

  @Test
  void joinFetchInitializesInverseCollectionWithBatchQuery() {
    List<String> queries = new ArrayList<>();
    SqlOperations sql =
        (SqlOperations)
            Proxy.newProxyInstance(
                SqlOperations.class.getClassLoader(),
                new Class<?>[] {SqlOperations.class},
                (p, m, a) -> {
                  String name = m.getName();
                  String statement = a != null && a.length > 0 && a[0] instanceof String s ? s : "";
                  if (name.equals("query") && !statement.isEmpty()) {
                    queries.add(statement);
                    RowMapper<?> mapper = (RowMapper<?>) a[1];
                    List<Object> rows = new ArrayList<>();
                    if (statement.contains("`jf_parents`")) {
                      rows.add(mapper.map(row(Map.of("id", 1L, "name", "p1"))));
                      rows.add(mapper.map(row(Map.of("id", 2L, "name", "p2"))));
                    } else if (statement.contains("`jf_children`")) {
                      rows.add(
                          mapper.map(
                              row(
                                  Map.of(
                                      "id", 10L,
                                      "name", "c10",
                                      "parent_id", 1L,
                                      "__nova_owner_id", 1L))));
                      rows.add(
                          mapper.map(
                              row(
                                  Map.of(
                                      "id", 20L,
                                      "name", "c20",
                                      "parent_id", 2L,
                                      "__nova_owner_id", 2L))));
                    }
                    return rows;
                  }
                  Class<?> r = m.getReturnType();
                  if (r == Optional.class) return Optional.empty();
                  if (r == List.class) return List.of();
                  if (r == Stream.class) return Stream.empty();
                  if (r == boolean.class) return false;
                  if (r == int.class) return 1;
                  if (r == long.class) return 0L;
                  if (r == int[].class) return new int[0];
                  if (r == SqlOperations.class) return p;
                  return null;
                });
    DataAccess access =
        (DataAccess)
            Proxy.newProxyInstance(
                DataAccess.class.getClassLoader(),
                new Class<?>[] {DataAccess.class},
                (p, m, a) -> null);
    EntityManagerFactory factory = EntityManagerFactory.builder(access, MySqlDialect.INSTANCE).build();
    EntityManager em = factory.createEntityManager(sql);
    List<Parent> parents = em.createQuery(Parent.class).joinFetch("children").getResultList();

    assertEquals(2, parents.size());
    assertEquals(2, queries.size(), "one query for parents and one batch query for children");
    assertEquals(1, parents.get(0).children.size());
    assertEquals("c10", parents.get(0).children.get(0).name);
    assertEquals(1, parents.get(1).children.size());
    assertEquals("c20", parents.get(1).children.get(0).name);
    assertTrue(queries.get(1).contains("`jf_children`"), queries.get(1));
  }
}
