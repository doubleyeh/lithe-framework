package io.lithe.data.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.DataAccess;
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
import io.lithe.data.orm.annotation.OneToOne;
import io.lithe.data.orm.annotation.Table;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MysqlOrmCascadeManyToManyTest {
  private static String url;
  private static String user;
  private static String password;

  @Entity
  @Table(name = "cm_details")
  public static class Detail {
    @Id Long id;
    String value;

    public String getValue() {
      return value;
    }
  }

  @Entity
  @Table(name = "cm_parents")
  public static class Parent {
    @Id Long id;
    String name;

    @OneToMany(
        mappedBy = "parent",
        fetch = FetchType.LAZY,
        cascade = {
          CascadeType.PERSIST,
          CascadeType.MERGE,
          CascadeType.REMOVE,
          CascadeType.REFRESH,
          CascadeType.DETACH
        },
        orphanRemoval = true)
    List<Child> children = new ArrayList<>();

    public String getName() {
      return name;
    }

    public List<Child> getChildren() {
      return children;
    }
  }

  @Entity
  @Table(name = "cm_children")
  public static class Child {
    @Id Long id;
    String name;

    @ManyToOne(
        fetch = FetchType.LAZY,
        cascade = {
          CascadeType.PERSIST,
          CascadeType.MERGE,
          CascadeType.REMOVE,
          CascadeType.REFRESH,
          CascadeType.DETACH
        })
    @JoinColumn(name = "parent_id")
    Parent parent;

    @OneToOne(
        fetch = FetchType.LAZY,
        cascade = {CascadeType.PERSIST, CascadeType.REMOVE},
        orphanRemoval = true)
    @JoinColumn(name = "detail_id")
    Detail detail;

    public String getName() {
      return name;
    }

    public Parent getParent() {
      return parent;
    }

    public Detail getDetail() {
      return detail;
    }
  }

  @Entity
  @Table(name = "cm_holders")
  public static class Holder {
    @Id Long id;
    String name;

    @OneToOne(fetch = FetchType.LAZY, cascade = CascadeType.PERSIST, orphanRemoval = true)
    @JoinColumn(name = "detail_id")
    Detail detail;
  }

  @Entity
  @Table(name = "cm_uowners")
  public static class UOwner {
    @Id Long id;
    String name;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "cm_uowner_tags", joinColumn = "owner_id", inverseJoinColumn = "tag_id")
    Set<UTag> tags = new LinkedHashSet<>();

    public Set<UTag> getTags() {
      return tags;
    }
  }

  @Entity
  @Table(name = "cm_utags")
  public static class UTag {
    @Id Long id;
    String value;
  }

  private DataAccess data;
  private EntityManagerFactory emf;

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
    data = JdbcDataAccess.builder(MySqlDataSources.create(url, user, password)).build();
    for (String table :
        List.of(
            "cm_uowner_tags",
            "cm_uowners",
            "cm_utags",
            "cm_holders",
            "cm_children",
            "cm_parents",
            "cm_details")) {
      data.sql().execute("DROP TABLE IF EXISTS " + table);
    }
    data.sql().execute("CREATE TABLE cm_details (id BIGINT PRIMARY KEY, value VARCHAR(50))");
    data.sql().execute("CREATE TABLE cm_parents (id BIGINT PRIMARY KEY, name VARCHAR(50))");
    data.sql()
        .execute(
            "CREATE TABLE cm_children (id BIGINT PRIMARY KEY, name VARCHAR(50), parent_id BIGINT, detail_id BIGINT)");
    data.sql()
        .execute(
            "CREATE TABLE cm_holders (id BIGINT PRIMARY KEY, name VARCHAR(50), detail_id BIGINT)");
    data.sql().execute("CREATE TABLE cm_utags (id BIGINT PRIMARY KEY, value VARCHAR(50))");
    data.sql().execute("CREATE TABLE cm_uowners (id BIGINT PRIMARY KEY, name VARCHAR(50))");
    data.sql().execute("CREATE TABLE cm_uowner_tags (owner_id BIGINT, tag_id BIGINT)");
    emf = EntityManagerFactory.builder(data, MySqlDialect.INSTANCE).build();
  }

  @AfterEach
  void tearDown() {
    data.close();
  }

  private void seedParentGraph() {
    emf.inTransaction(
        em -> {
          Parent parent = new Parent();
          parent.id = 10L;
          parent.name = "parent-10";
          Child first = new Child();
          first.id = 100L;
          first.name = "child-100";
          first.parent = parent;
          Detail firstDetail = new Detail();
          firstDetail.id = 1000L;
          firstDetail.value = "detail-1000";
          first.detail = firstDetail;
          Child second = new Child();
          second.id = 101L;
          second.name = "child-101";
          second.parent = parent;
          Detail secondDetail = new Detail();
          secondDetail.id = 1001L;
          secondDetail.value = "detail-1001";
          second.detail = secondDetail;
          parent.children.add(first);
          parent.children.add(second);
          em.persist(parent);
          return null;
        });
  }

  @Test
  void cascadeRemoveCyclesAndOrphanRemovalDeleteConfiguredTargets() {
    seedParentGraph();
    emf.inTransaction(
        em -> {
          Parent parent = em.find(Parent.class, 10L);
          em.remove(parent);
          return null;
        });
    assertEquals(0L, data.queryForLong("SELECT COUNT(*) FROM cm_parents"));
    assertEquals(0L, data.queryForLong("SELECT COUNT(*) FROM cm_children"));
    assertEquals(0L, data.queryForLong("SELECT COUNT(*) FROM cm_details"));

    seedParentGraph();
    emf.inTransaction(
        em -> {
          Parent parent = em.find(Parent.class, 10L);
          Child removed = parent.children.remove(0);
          assertEquals(100L, removed.id);
          return null;
        });
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM cm_parents"));
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM cm_children"));
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM cm_details"));
    assertEquals(0L, data.queryForLong("SELECT COUNT(*) FROM cm_details WHERE id = 1000"));
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM cm_details WHERE id = 1001"));

    AtomicReference<Long> holderId = new AtomicReference<>();
    emf.inTransaction(
        em -> {
          Holder holder = new Holder();
          holder.id = 20L;
          holder.name = "holder-20";
          Detail detail = new Detail();
          detail.id = 2000L;
          detail.value = "holder-detail";
          holder.detail = detail;
          em.persist(holder);
          em.flush();
          holderId.set(holder.id);
          return null;
        });
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM cm_details WHERE id = 2000"));
    emf.inTransaction(
        em -> {
          Holder holder = em.find(Holder.class, holderId.get());
          assertTrue(holder.detail != null);
          holder.detail = null;
          return null;
        });
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM cm_holders"));
    assertNull(data.queryScalar("SELECT detail_id FROM cm_holders WHERE id = 20").orElse(null));
    assertEquals(0L, data.queryForLong("SELECT COUNT(*) FROM cm_details WHERE id = 2000"));
  }

  @Test
  void cascadeRefreshUsesInitializedLazyCollectionsAndMergeReplacesCollections() {
    seedParentGraph();
    emf.inTransaction(
        em -> {
          Parent parent = em.find(Parent.class, 10L);
          assertEquals(2, parent.children.size());
          parent.name = "dirty-parent";
          parent.children.get(0).name = "dirty-child";
          em.sql().update("UPDATE cm_parents SET name = ? WHERE id = 10", "db-parent");
          em.sql().update("UPDATE cm_children SET name = ? WHERE id = 100", "db-child-100");
          em.sql().update("UPDATE cm_children SET name = ? WHERE id = 101", "db-child-101");
          em.refresh(parent);
          assertEquals("db-parent", parent.name);
          assertEquals("db-child-100", parent.children.get(0).name);
          assertEquals("db-child-101", parent.children.get(1).name);
          return null;
        });

    Parent detachedParent = new Parent();
    detachedParent.id = 10L;
    detachedParent.name = "merged-parent";
    Child keep = new Child();
    keep.id = 100L;
    keep.name = "merged-child";
    keep.parent = detachedParent;
    detachedParent.children.add(keep);
    emf.inTransaction(
        em -> {
          Parent merged = em.merge(detachedParent);
          assertEquals(1, merged.children.size());
          return null;
        });
    assertEquals(
        "merged-parent",
        data.queryScalar("SELECT name FROM cm_parents WHERE id = 10").orElseThrow());
    assertEquals(
        "merged-child",
        data.queryScalar("SELECT name FROM cm_children WHERE id = 100").orElseThrow());
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM cm_children"));
    assertEquals(0L, data.queryForLong("SELECT COUNT(*) FROM cm_children WHERE id = 101"));
  }

  @Test
  void unidirectionalManyToManyUsesSetsAndCleansJoinRowsWhenTargetOrOwnerDeleted() {
    emf.inTransaction(
        em -> {
          UTag first = new UTag();
          first.id = 1L;
          first.value = "t1";
          UTag second = new UTag();
          second.id = 2L;
          second.value = "t2";
          em.persist(first);
          em.persist(second);
          UOwner owner = new UOwner();
          owner.id = 10L;
          owner.name = "owner-10";
          owner.tags.add(first);
          owner.tags.add(second);
          em.persist(owner);
          return null;
        });
    assertEquals(2L, data.queryForLong("SELECT COUNT(*) FROM cm_uowner_tags"));
    emf.inTransaction(
        em -> {
          UOwner owner = em.find(UOwner.class, 10L);
          assertTrue(owner.getTags() instanceof Set<?>);
          assertEquals(2, owner.tags.size());
          UTag first = em.find(UTag.class, 1L);
          owner.tags.remove(first);
          em.flush();
          return null;
        });
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM cm_uowner_tags"));
    assertEquals(
        0L,
        data.queryForLong(
            "SELECT COUNT(*) FROM cm_uowner_tags WHERE owner_id = 10 AND tag_id = 1"));

    emf.inTransaction(
        em -> {
          UTag remaining = em.find(UTag.class, 2L);
          em.remove(remaining);
          return null;
        });
    assertEquals(
        0L,
        data.queryForLong("SELECT COUNT(*) FROM cm_uowner_tags"),
        "deleting a unidirectional ManyToMany target must clear join rows");
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM cm_uowners"));

    emf.inTransaction(
        em -> {
          UOwner owner = em.find(UOwner.class, 10L);
          em.remove(owner);
          return null;
        });
    assertEquals(0L, data.queryForLong("SELECT COUNT(*) FROM cm_uowners"));
    assertEquals(
        1L,
        data.queryForLong("SELECT COUNT(*) FROM cm_utags WHERE id = 1"),
        "unconfigured ManyToMany relation must not cascade REMOVE");
  }
}
