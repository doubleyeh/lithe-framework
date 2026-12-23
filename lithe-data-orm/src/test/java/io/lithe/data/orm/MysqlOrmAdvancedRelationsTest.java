package io.lithe.data.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.DataAccess;
import io.lithe.data.SqlEvent;
import io.lithe.data.dialect.mysql.MySqlDataSources;
import io.lithe.data.dialect.mysql.MySqlDialect;
import io.lithe.data.jdbc.JdbcDataAccess;
import io.lithe.data.orm.annotation.CascadeType;
import io.lithe.data.orm.annotation.Entity;
import io.lithe.data.orm.annotation.FetchType;
import io.lithe.data.orm.annotation.Id;
import io.lithe.data.orm.annotation.JoinColumn;
import io.lithe.data.orm.annotation.JoinTable;
import io.lithe.data.orm.annotation.ManyToMany;
import io.lithe.data.orm.annotation.ManyToOne;
import io.lithe.data.orm.annotation.OneToMany;
import io.lithe.data.orm.annotation.Table;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MysqlOrmAdvancedRelationsTest {
  private static String url;
  private static String user;
  private static String password;

  @Entity
  @Table(name = "adv_tags")
  public static class Tag {
    @Id Long id;
    String value;
  }

  @Entity
  @Table(name = "adv_parents")
  public static class Parent {
    @Id Long id;
    String name;

    @ManyToOne(
        fetch = FetchType.EAGER,
        cascade = {
          CascadeType.PERSIST,
          CascadeType.MERGE,
          CascadeType.REMOVE,
          CascadeType.REFRESH,
          CascadeType.DETACH
        })
    @JoinColumn(name = "tag_id")
    Tag tag;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "other_tag_id")
    Tag otherTag;

    @OneToMany(
        mappedBy = "parent",
        fetch = FetchType.EAGER,
        cascade = {
          CascadeType.PERSIST,
          CascadeType.MERGE,
          CascadeType.REMOVE,
          CascadeType.REFRESH,
          CascadeType.DETACH
        })
    List<Child> children = new ArrayList<>();
  }

  @Entity
  @Table(name = "adv_children")
  public static class Child {
    @Id Long id;
    String name;

    @ManyToOne(
        fetch = FetchType.EAGER,
        cascade = {
          CascadeType.PERSIST,
          CascadeType.MERGE,
          CascadeType.REMOVE,
          CascadeType.REFRESH,
          CascadeType.DETACH
        })
    @JoinColumn(name = "parent_id")
    Parent parent;
  }

  @Entity
  @Table(name = "mm_users")
  public static class MmUser {
    @Id Long id;
    String name;

    @ManyToMany(
        fetch = FetchType.LAZY,
        cascade = {CascadeType.PERSIST, CascadeType.REMOVE})
    @JoinTable(name = "mm_user_roles", joinColumn = "user_id", inverseJoinColumn = "role_id")
    List<MmRole> roles = new ArrayList<>();
  }

  @Entity
  @Table(name = "mm_roles")
  public static class MmRole {
    @Id Long id;
    String name;

    @ManyToMany(mappedBy = "roles", fetch = FetchType.LAZY)
    List<MmUser> users = new ArrayList<>();
  }

  private DataAccess data;
  private EntityManagerFactory emf;
  private List<SqlEvent> events;

  @BeforeAll
  static void env() {
    url = System.getenv("LITHE_TEST_MYSQL_URL");
    user = System.getenv("LITHE_TEST_MYSQL_USER");
    password = System.getenv("LITHE_TEST_MYSQL_PASSWORD");
    Assumptions.assumeTrue(
        url != null && !url.isBlank() && user != null, "Set LITHE_TEST_MYSQL_* env");
    if (password == null) password = "";
  }

  @BeforeEach
  void setUp() {
    events = new CopyOnWriteArrayList<>();
    data =
        JdbcDataAccess.builder(MySqlDataSources.create(url, user, password))
            .sqlListener(events::add)
            .build();
    for (String table :
        List.of(
            "mm_user_roles", "mm_users", "mm_roles", "adv_children", "adv_parents", "adv_tags")) {
      data.sql().execute("DROP TABLE IF EXISTS " + table);
    }
    data.sql().execute("CREATE TABLE adv_tags (id BIGINT PRIMARY KEY, value VARCHAR(50))");
    data.sql()
        .execute(
            "CREATE TABLE adv_parents (id BIGINT PRIMARY KEY, name VARCHAR(50), tag_id BIGINT, other_tag_id BIGINT)");
    data.sql()
        .execute(
            "CREATE TABLE adv_children (id BIGINT PRIMARY KEY, name VARCHAR(50), parent_id BIGINT)");
    data.sql().execute("CREATE TABLE mm_roles (id BIGINT PRIMARY KEY, name VARCHAR(50))");
    data.sql().execute("CREATE TABLE mm_users (id BIGINT PRIMARY KEY, name VARCHAR(50))");
    data.sql().execute("CREATE TABLE mm_user_roles (user_id BIGINT, role_id BIGINT)");
    emf = EntityManagerFactory.builder(data, MySqlDialect.INSTANCE).build();
    events.clear();
  }

  @AfterEach
  void tearDown() {
    data.close();
  }

  private void seedGraph() {
    emf.inTransaction(
        em -> {
          Tag tag = new Tag();
          tag.id = 1L;
          tag.value = "tag-1";
          Tag other = new Tag();
          other.id = 2L;
          other.value = "other-1";
          em.persist(other);
          Parent parent = new Parent();
          parent.id = 10L;
          parent.name = "parent-10";
          parent.tag = tag;
          parent.otherTag = other;
          Child child = new Child();
          child.id = 100L;
          child.name = "child-100";
          child.parent = parent;
          parent.children.add(child);
          em.persist(parent);
          return null;
        });
  }

  @Test
  void cascadesPersistMergeRefreshDetachAndRespectsUnconfiguredRelations() {
    seedGraph();
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM adv_parents"));
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM adv_children"));
    assertEquals(2L, data.queryForLong("SELECT COUNT(*) FROM adv_tags"));

    AtomicReference<Parent> detached = new AtomicReference<>();
    emf.inTransaction(
        em -> {
          Parent parent = em.find(Parent.class, 10L);
          parent.name = "detached-name";
          parent.tag.value = "detached-tag";
          parent.otherTag.value = "detached-other";
          parent.children.get(0).name = "detached-child";
          detached.set(parent);
          return null;
        });
    // reload untouched values in a new context after force-changing DB through raw SQL
    data.sql().update("UPDATE adv_parents SET name = ? WHERE id = 10", "db-parent");
    data.sql().update("UPDATE adv_children SET name = ? WHERE id = 100", "db-child");
    data.sql().update("UPDATE adv_tags SET value = ? WHERE id = 1", "db-tag");
    data.sql().update("UPDATE adv_tags SET value = ? WHERE id = 2", "db-other");

    emf.inTransaction(
        em -> {
          Parent parent = em.find(Parent.class, 10L);
          parent.name = "mutated-parent";
          parent.tag.value = "mutated-tag";
          parent.otherTag.value = "mutated-other";
          parent.children.get(0).name = "mutated-child";
          em.refresh(parent);
          assertEquals("db-parent", parent.name);
          assertEquals("db-tag", parent.tag.value, "cascade REFRESH must refresh configured Tag");
          assertEquals(
              "db-child",
              parent.children.get(0).name,
              "cascade REFRESH must refresh configured Child");
          assertEquals(
              "mutated-other",
              parent.otherTag.value,
              "unconfigured relation must not cascade REFRESH");
          em.detach(parent);
          assertEquals(EntityState.DETACHED, em.state(parent));
          assertEquals(
              EntityState.DETACHED,
              em.state(parent.tag),
              "cascade DETACH must detach configured Tag");
          assertEquals(
              EntityState.DETACHED,
              em.state(parent.children.get(0)),
              "cascade DETACH must detach configured Child");
          assertEquals(
              EntityState.MANAGED,
              em.state(parent.otherTag),
              "unconfigured relation must not cascade DETACH");
          return null;
        });
    // the managed unconfigured Tag was dirtied above and flushed on commit; restore its DB value
    data.sql().update("UPDATE adv_tags SET value = ? WHERE id = 2", "db-other");

    Tag detachedTag = new Tag();
    detachedTag.id = 1L;
    detachedTag.value = "merged-tag";
    Tag detachedOther = new Tag();
    detachedOther.id = 2L;
    detachedOther.value = "merged-other-not-cascade";
    Parent detachedParent = new Parent();
    detachedParent.id = 10L;
    detachedParent.name = "will-merge";
    detachedParent.tag = detachedTag;
    detachedParent.otherTag = detachedOther;
    Child detachedChild = new Child();
    detachedChild.id = 100L;
    detachedChild.name = "merged-child";
    detachedChild.parent = detachedParent;
    detachedParent.children.add(detachedChild);

    emf.inTransaction(
        em -> {
          Parent merged = em.merge(detachedParent);
          assertTrue(em.contains(merged));
          return null;
        });
    assertEquals(
        "will-merge", data.queryScalar("SELECT name FROM adv_parents WHERE id = 10").orElseThrow());
    assertEquals(
        "merged-child",
        data.queryScalar("SELECT name FROM adv_children WHERE id = 100").orElseThrow());
    assertEquals(
        "merged-tag", data.queryScalar("SELECT value FROM adv_tags WHERE id = 1").orElseThrow());
    assertEquals(
        "db-other",
        data.queryScalar("SELECT value FROM adv_tags WHERE id = 2").orElseThrow(),
        "unconfigured relation must not cascade MERGE");

    emf.inTransaction(
        em -> {
          Parent parent = em.find(Parent.class, 10L);
          em.remove(parent);
          return null;
        });
    assertEquals(0L, data.queryForLong("SELECT COUNT(*) FROM adv_parents"));
    assertEquals(0L, data.queryForLong("SELECT COUNT(*) FROM adv_children"));
    assertEquals(
        0L,
        data.queryForLong("SELECT COUNT(*) FROM adv_tags WHERE id = 1"),
        "cascade REMOVE deletes configured Tag");
    assertEquals(
        1L,
        data.queryForLong("SELECT COUNT(*) FROM adv_tags WHERE id = 2"),
        "unconfigured relation keeps Tag");
  }

  @Test
  void manyToManyBidirectionalLoadingSyncDedupAndInverseOnlyBehavior() {
    emf.inTransaction(
        em -> {
          MmRole r1 = new MmRole();
          r1.id = 1L;
          r1.name = "R1";
          MmRole r2 = new MmRole();
          r2.id = 2L;
          r2.name = "R2";
          MmUser u1 = new MmUser();
          u1.id = 10L;
          u1.name = "U1";
          u1.roles.add(r1);
          MmUser u2 = new MmUser();
          u2.id = 11L;
          u2.name = "U2";
          u2.roles.add(r1);
          em.persist(r1);
          em.persist(r2);
          em.persist(u1);
          em.persist(u2);
          return null;
        });
    assertEquals(2L, data.queryForLong("SELECT COUNT(*) FROM mm_user_roles"));
    events.clear();

    AtomicReference<MmUser> detachedUser = new AtomicReference<>();
    emf.inTransaction(
        em -> {
          MmUser user = em.find(MmUser.class, 10L);
          assertEquals(
              0,
              events.stream().filter(e -> e.sql().contains("mm_user_roles")).count(),
              "LAZY M2M not loaded eagerly");
          assertEquals(1, user.roles.size());
          assertEquals("R1", user.roles.get(0).name);
          long joinSql = events.stream().filter(e -> e.sql().contains("mm_user_roles")).count();
          assertEquals(1, joinSql);
          assertEquals(1, user.roles.size());
          assertEquals(
              joinSql,
              events.stream().filter(e -> e.sql().contains("mm_user_roles")).count(),
              "no duplicate SQL on repeat access");
          MmRole role = em.find(MmRole.class, 1L);
          assertEquals(2, role.users.size(), "inverse mappedBy loads bidirectional users");
          assertTrue(role.users.contains(user));
          detachedUser.set(user);
          return null;
        });

    emf.inTransaction(
        em -> {
          MmUser user = em.find(MmUser.class, 10L);
          assertEquals(1, user.roles.size());
          MmRole r2 = em.find(MmRole.class, 2L);
          assertEquals(0, r2.users.size());
          user.roles.add(r2);
          user.roles.add(r2);
          r2.users.add(user);
          return null;
        });
    assertEquals(
        3L,
        data.queryForLong("SELECT COUNT(*) FROM mm_user_roles"),
        "duplicate owning add inserts one join row");
    assertEquals(
        1L,
        data.queryForLong("SELECT COUNT(*) FROM mm_user_roles WHERE user_id = 10 AND role_id = 2"));
    emf.inTransaction(
        em -> {
          MmUser user = em.find(MmUser.class, 10L);
          MmRole role = em.find(MmRole.class, 2L);
          assertEquals(2, user.roles.size());
          assertTrue(role.users.contains(user));
          return null;
        });

    // inverse-only change must not alter DB join table
    emf.inTransaction(
        em -> {
          MmUser user = em.find(MmUser.class, 10L);
          MmRole r1 = em.find(MmRole.class, 1L);
          assertTrue(r1.users.contains(user));
          r1.users.remove(user);
          return null;
        });
    assertEquals(
        1L,
        data.queryForLong("SELECT COUNT(*) FROM mm_user_roles WHERE user_id = 10 AND role_id = 1"),
        "modifying only inverse side must not mutate join table");

    // owning removal removes join row and syncs initialized inverse collection
    emf.inTransaction(
        em -> {
          MmUser user = em.find(MmUser.class, 10L);
          MmRole r1 = em.find(MmRole.class, 1L);
          assertTrue(r1.users.contains(user));
          user.roles.remove(r1);
          return null;
        });
    assertEquals(
        0L,
        data.queryForLong("SELECT COUNT(*) FROM mm_user_roles WHERE user_id = 10 AND role_id = 1"));
    assertEquals(
        1L,
        data.queryForLong("SELECT COUNT(*) FROM mm_user_roles WHERE user_id = 10 AND role_id = 2"));

    // removing inverse-side role cleans join rows
    emf.inTransaction(
        em -> {
          MmRole r2 = em.find(MmRole.class, 2L);
          em.remove(r2);
          return null;
        });
    assertEquals(0L, data.queryForLong("SELECT COUNT(*) FROM mm_user_roles WHERE role_id = 2"));

    // removing owning user cascades REMOVE to its roles and cleans join rows
    emf.inTransaction(
        em -> {
          MmUser user = em.find(MmUser.class, 11L);
          em.remove(user);
          return null;
        });
    assertEquals(0L, data.queryForLong("SELECT COUNT(*) FROM mm_user_roles WHERE user_id = 11"));
    assertEquals(
        0L,
        data.queryForLong("SELECT COUNT(*) FROM mm_roles WHERE id = 1"),
        "cascade REMOVE deletes related role");
  }
}
