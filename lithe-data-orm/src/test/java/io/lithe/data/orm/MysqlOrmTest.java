package io.lithe.data.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.DataAccess;
import io.lithe.data.LazyInitializationException;
import io.lithe.data.OptimisticLockException;
import io.lithe.data.PersistenceException;
import io.lithe.data.SqlEvent;
import io.lithe.data.dialect.mysql.MySqlDataSources;
import io.lithe.data.dialect.mysql.MySqlDialect;
import io.lithe.data.jdbc.JdbcDataAccess;
import io.lithe.data.orm.annotation.CascadeType;
import io.lithe.data.orm.annotation.Column;
import io.lithe.data.orm.annotation.Embeddable;
import io.lithe.data.orm.annotation.Embedded;
import io.lithe.data.orm.annotation.Entity;
import io.lithe.data.orm.annotation.FetchType;
import io.lithe.data.orm.annotation.GeneratedValue;
import io.lithe.data.orm.annotation.GenerationType;
import io.lithe.data.orm.annotation.Id;
import io.lithe.data.orm.annotation.JoinColumn;
import io.lithe.data.orm.annotation.JoinTable;
import io.lithe.data.orm.annotation.ManyToMany;
import io.lithe.data.orm.annotation.ManyToOne;
import io.lithe.data.orm.annotation.OneToMany;
import io.lithe.data.orm.annotation.Table;
import io.lithe.data.orm.annotation.Transient;
import io.lithe.data.orm.annotation.Version;
import io.lithe.data.orm.cache.SimpleSecondLevelCache;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MysqlOrmTest {

  private static String url;
  private static String user;
  private static String password;

  @Entity(name = "user")
  @Table(name = "orm_users")
  public static class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    String name;
    String email;
    @Version Long version;
    @Transient String ignored;
    @Embedded Address address;

    @OneToMany(
        mappedBy = "user",
        cascade = {CascadeType.PERSIST, CascadeType.REMOVE},
        orphanRemoval = true)
    List<Post> posts = new ArrayList<>();

    @ManyToMany(
        fetch = FetchType.LAZY,
        cascade = {CascadeType.PERSIST})
    @JoinTable(name = "orm_user_roles", joinColumn = "user_id", inverseJoinColumn = "role_id")
    List<Role> roles = new ArrayList<>();
  }

  @Embeddable
  public static class Address {
    String city;
    String zip;
  }

  @Entity
  @Table(name = "orm_posts")
  public static class Post {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    String title;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    User user;
  }

  @Entity
  @Table(name = "orm_roles")
  public static class Role {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    String name;
  }

  @Entity
  @Table(name = "orm_simple")
  public static class Simple {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    String value;

    @Column(name = "amount")
    BigDecimal amount;
  }

  public record UserView(Long id, String name) {}

  private DataAccess data;
  private EntityManagerFactory emf;
  private List<SqlEvent> events;

  @BeforeAll
  static void env() {
    url = System.getenv("LITHE_TEST_MYSQL_URL");
    user = System.getenv("LITHE_TEST_MYSQL_USER");
    password = System.getenv("LITHE_TEST_MYSQL_PASSWORD");
    Assumptions.assumeTrue(
        url != null && !url.isBlank() && user != null,
        "Set LITHE_TEST_MYSQL_* env for MySQL ORM tests");
    if (password == null) password = "";
  }

  @BeforeEach
  void setUp() {
    events = new CopyOnWriteArrayList<>();
    data =
        JdbcDataAccess.builder(MySqlDataSources.create(url, user, password))
            .fetchSize(64)
            .sqlListener(events::add)
            .build();
    data.sql().execute("DROP TABLE IF EXISTS orm_user_roles");
    data.sql().execute("DROP TABLE IF EXISTS orm_posts");
    data.sql().execute("DROP TABLE IF EXISTS orm_roles");
    data.sql().execute("DROP TABLE IF EXISTS orm_users");
    data.sql().execute("DROP TABLE IF EXISTS orm_simple");
    data.sql()
        .execute(
            "CREATE TABLE orm_users (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(100), email VARCHAR(100), version BIGINT, city VARCHAR(100), zip VARCHAR(20))");
    data.sql()
        .execute(
            "CREATE TABLE orm_posts (id BIGINT AUTO_INCREMENT PRIMARY KEY, title VARCHAR(100), user_id BIGINT, CONSTRAINT fk_post_user FOREIGN KEY (user_id) REFERENCES orm_users(id))");
    data.sql()
        .execute(
            "CREATE TABLE orm_roles (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(100))");
    data.sql().execute("CREATE TABLE orm_user_roles (user_id BIGINT, role_id BIGINT)");
    data.sql()
        .execute(
            "CREATE TABLE orm_simple (id BIGINT AUTO_INCREMENT PRIMARY KEY, value VARCHAR(100), amount DECIMAL(12,2))");
    emf =
        EntityManagerFactory.builder(data, MySqlDialect.INSTANCE)
            .metadataRegistry(new io.lithe.data.orm.metadata.EntityMetadataRegistry())
            .build();
    events.clear();
  }

  @AfterEach
  void tearDown() {
    data.close();
  }

  @Test
  void persistFindIdentityDirtyCheckingAndVersioning() {
    AtomicReference<User> reference = new AtomicReference<>();
    emf.inTransaction(
        em -> {
          User user = new User();
          user.name = "Alice";
          user.email = "alice@example.com";
          user.ignored = "transient";
          Address address = new Address();
          address.city = "Shanghai";
          address.zip = "200000";
          user.address = address;
          em.persist(user);
          assertEquals(EntityState.MANAGED, em.state(user));
          assertNull(user.id);
          em.flush();
          assertNotNull(user.id);
          assertTrue(em.contains(user));
          assertSame(user, em.find(User.class, user.id));
          reference.set(user);
          return null;
        });
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM orm_users"));
    assertEquals("Shanghai", data.queryScalar("SELECT city FROM orm_users").orElseThrow());
    assertEquals("Alice", data.queryScalar("SELECT name FROM orm_users").orElseThrow());

    emf.inTransaction(
        em -> {
          User loaded = em.find(User.class, reference.get().id);
          assertEquals(EntityState.MANAGED, em.state(loaded));
          events.clear();
          loaded.name = "Alice2";
          em.flush();
          assertTrue(
              events.stream()
                  .anyMatch(e -> e.sql().contains("UPDATE") && e.sql().contains("name")));
          assertTrue(
              events.stream()
                  .noneMatch(e -> e.sql().contains("UPDATE") && e.sql().contains("email")));
          assertTrue(events.stream().anyMatch(e -> e.sql().contains("version")));
          assertEquals(1L, loaded.version);
          return null;
        });
    assertEquals("Alice2", data.queryScalar("SELECT name FROM orm_users").orElseThrow());
    assertEquals(1L, data.queryForLong("SELECT version FROM orm_users"));
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  User loaded = em.find(User.class, reference.get().id);
                  em.detach(loaded);
                  em.persist(loaded);
                  return null;
                }));
  }

  @Test
  void rollbackMergeRefreshDetachClearAndRemove() {
    AtomicReference<Long> idRef = new AtomicReference<>();
    assertThrows(
        IllegalStateException.class,
        () ->
            emf.inTransaction(
                em -> {
                  User user = new User();
                  user.name = "Rollback";
                  em.persist(user);
                  throw new IllegalStateException("rollback");
                }));
    assertEquals(0L, data.queryForLong("SELECT COUNT(*) FROM orm_users"));

    emf.inTransaction(
        em -> {
          User user = new User();
          user.name = "One";
          user.email = "one@example.com";
          em.persist(user);
          em.flush();
          idRef.set(user.id);
          return null;
        });

    emf.inTransaction(
        em -> {
          User managed = em.find(User.class, idRef.get());
          assertNotNull(managed);
          em.clear();
          assertFalse(em.contains(managed));
          assertEquals(EntityState.DETACHED, em.state(managed));
          managed.name = "Merged";
          User merged = em.merge(managed);
          assertTrue(em.contains(merged));
          assertSame(merged, em.find(User.class, idRef.get()));
          em.flush();

          User refreshed = em.find(User.class, idRef.get());
          em.sql().update("UPDATE orm_users SET name = ? WHERE id = ?", "Refreshed", idRef.get());
          em.refresh(refreshed);
          assertEquals("Refreshed", refreshed.name);

          refreshed.name = "Unflushed";
          assertThrows(PersistenceException.class, em::clear);
          refreshed.name = "Refreshed";
          em.flush();
          em.clear();

          User toRemove = em.find(User.class, idRef.get());
          em.remove(toRemove);
          em.flush();
          assertNull(em.find(User.class, idRef.get()));
          return null;
        });
    assertEquals(0L, data.queryForLong("SELECT COUNT(*) FROM orm_users"));
  }

  @Test
  void relationsLazyBatchFetchOrphanRemovalCascadeAndManyToMany() {
    AtomicReference<List<Long>> ids = new AtomicReference<>();
    emf.inTransaction(
        em -> {
          Role admin = new Role();
          admin.name = "ADMIN";
          List<Long> userIds = new ArrayList<>();
          for (int i = 0; i < 3; i++) {
            User user = new User();
            user.name = "user-" + i;
            Post post = new Post();
            post.title = "post-" + i;
            post.user = user;
            user.posts.add(post);
            if (i == 0) user.roles.add(admin);
            em.persist(user);
            em.flush();
            userIds.add(user.id);
          }
          ids.set(userIds);
          return null;
        });
    assertEquals(3L, data.queryForLong("SELECT COUNT(*) FROM orm_users"));
    assertEquals(3L, data.queryForLong("SELECT COUNT(*) FROM orm_posts"));
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM orm_roles"));
    assertEquals(1L, data.queryForLong("SELECT COUNT(*) FROM orm_user_roles"));

    AtomicReference<User> detachedUser = new AtomicReference<>();
    emf.inTransaction(
        em -> {
          List<User> users = em.createQuery(User.class).orderBy("id", true).getResultList();
          assertEquals(3, users.size());
          User first = users.get(0);
          int before = events.size();
          assertEquals(1, first.posts.size());
          int afterFirst = events.size();
          assertEquals(
              1, afterFirst - before, "batch fetch should load all owner collections in one SQL");
          assertEquals(1, users.get(1).posts.size());
          assertEquals(1, users.get(2).posts.size());
          assertEquals(
              afterFirst, events.size(), "other owners must be loaded by the same batch query");
          assertEquals(1, first.roles.size());
          assertEquals("ADMIN", first.roles.get(0).name);
          return null;
        });
    AtomicReference<Long> lazyId = new AtomicReference<>();
    emf.inTransaction(
        em -> {
          User lazy = new User();
          lazy.name = "lazy";
          Post post = new Post();
          post.title = "lazy-post";
          post.user = lazy;
          lazy.posts.add(post);
          em.persist(lazy);
          em.flush();
          lazyId.set(lazy.id);
          return null;
        });
    emf.inTransaction(
        em -> {
          detachedUser.set(em.find(User.class, lazyId.get()));
          return null;
        });
    assertThrows(LazyInitializationException.class, () -> detachedUser.get().posts.size());

    AtomicReference<Long> firstId = new AtomicReference<>();
    emf.inTransaction(
        em -> {
          User user = em.find(User.class, ids.get().get(1));
          assertEquals(1, user.posts.size());
          user.posts.clear();
          em.flush();
          firstId.set(user.id);
          return null;
        });
    assertEquals(3L, data.queryForLong("SELECT COUNT(*) FROM orm_posts"));

    emf.inTransaction(
        em -> {
          User user = em.find(User.class, firstId.get());
          em.remove(user);
          em.flush();
          return null;
        });
    assertEquals(3L, data.queryForLong("SELECT COUNT(*) FROM orm_users"));
    assertEquals(
        1L,
        data.queryForLong("SELECT COUNT(*) FROM orm_posts WHERE user_id = ?", ids.get().get(0)));
  }

  @Test
  void queryBuilderConditionsPaginationDtoProjectionLocksOptimisticAndCache() {
    emf.inTransaction(
        em -> {
          for (int i = 0; i < 4; i++) {
            User user = new User();
            user.name = i == 2 ? "Bob" : "Alice" + i;
            user.email = "u" + i + "@example.com";
            em.persist(user);
          }
          return null;
        });
    emf.inTransaction(
        em -> {
          assertEquals(1L, em.createQuery(User.class).where("name", "Bob").count());
          assertEquals(1, em.createQuery(User.class).where("name", "Bob").getResultList().size());
          List<User> ordered =
              em.createQuery(User.class).orderBy("id", true).limit(2).offset(1).getResultList();
          assertEquals(2, ordered.size());
          assertEquals("Alice1", ordered.get(0).name, events.toString());
          assertEquals(
              3, em.createQuery(User.class).orderBy("id", false).limit(3).getResultList().size());
          assertTrue(em.createQuery(User.class).where("id", -1).getSingleResult().isEmpty());
          List<UserView> views =
              em.createQuery(User.class).where("name", "Bob").getResultList(UserView.class);
          assertEquals(1, views.size());
          assertEquals("Bob", views.get(0).name());

          User bob =
              em.createQuery(User.class).where("name", "Bob").getSingleResult().orElseThrow();
          events.clear();
          User locked = em.find(User.class, bob.id, LockModeType.PESSIMISTIC_WRITE);
          assertTrue(events.stream().anyMatch(e -> e.sql().contains("FOR UPDATE")));
          events.clear();
          em.lock(locked, LockModeType.PESSIMISTIC_READ);
          assertTrue(events.stream().anyMatch(e -> e.sql().contains("FOR SHARE")));
          return null;
        });

    assertThrows(
        OptimisticLockException.class,
        () ->
            emf.inTransaction(
                em -> {
                  User bob =
                      em.createQuery(User.class)
                          .where("name", "Bob")
                          .getSingleResult()
                          .orElseThrow();
                  Long id = bob.id;
                  data.sql()
                      .update(
                          "UPDATE orm_users SET name = ?, version = version + 1 WHERE id = ?",
                          "External",
                          id);
                  bob.name = "Mine";
                  return null;
                }));
    assertEquals(
        "External",
        data.queryScalar("SELECT name FROM orm_users WHERE name = 'External'").orElse("missing"));

    EntityManagerFactory cachedFactory =
        EntityManagerFactory.builder(data, MySqlDialect.INSTANCE)
            .secondLevelCache(new SimpleSecondLevelCache(100, Duration.ofMinutes(1)))
            .build();
    AtomicReference<Long> simpleId = new AtomicReference<>();
    cachedFactory.inTransaction(
        em -> {
          Simple simple = new Simple();
          simple.value = "v1";
          simple.amount = new BigDecimal("1.25");
          em.persist(simple);
          em.flush();
          simpleId.set(simple.id);
          return null;
        });
    events.clear();
    cachedFactory.inTransaction(
        em -> {
          Simple loaded = em.find(Simple.class, simpleId.get());
          assertEquals("v1", loaded.value);
          return null;
        });
    int afterFirst = events.size();
    cachedFactory.inTransaction(
        em -> {
          Simple loaded = em.find(Simple.class, simpleId.get());
          assertEquals("v1", loaded.value);
          return null;
        });
    assertEquals(afterFirst, events.size(), "second transaction should hit second-level cache");
    cachedFactory.inTransaction(
        em -> {
          Simple loaded = em.find(Simple.class, simpleId.get());
          loaded.value = "v2";
          return null;
        });
    cachedFactory.inTransaction(
        em -> {
          Simple loaded = em.find(Simple.class, simpleId.get());
          assertEquals("v2", loaded.value);
          return null;
        });
    cachedFactory.dataAccess().close();
  }
}
