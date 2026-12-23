package io.lithe.data.orm;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.DataAccess;
import io.lithe.data.PersistenceException;
import io.lithe.data.dialect.mysql.MySqlDataSources;
import io.lithe.data.dialect.mysql.MySqlDialect;
import io.lithe.data.jdbc.JdbcDataAccess;
import io.lithe.data.orm.annotation.Entity;
import io.lithe.data.orm.annotation.GeneratedValue;
import io.lithe.data.orm.annotation.GenerationType;
import io.lithe.data.orm.annotation.Id;
import io.lithe.data.orm.annotation.JoinColumn;
import io.lithe.data.orm.annotation.ManyToMany;
import io.lithe.data.orm.annotation.ManyToOne;
import io.lithe.data.orm.annotation.OneToMany;
import io.lithe.data.orm.annotation.OneToOne;
import io.lithe.data.orm.annotation.PostPersist;
import io.lithe.data.orm.annotation.Table;
import io.lithe.data.orm.annotation.Version;
import io.lithe.data.orm.metadata.EntityMetadataRegistry;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MysqlOrmErrorPathsTest {

  private static String url;
  private static String user;
  private static String password;

  @Entity
  @Table(name = "orm_e_ref")
  public static class Ref {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    String name;

    public String describe() {
      return name;
    }
  }

  @Entity
  @Table(name = "orm_e_owner")
  public static class Owner {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    String name;

    @OneToMany(mappedBy = "owner")
    Set<Child> children = new HashSet<>();
  }

  @Entity
  @Table(name = "orm_e_child")
  public static class Child {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    String name;

    @ManyToOne
    @JoinColumn(name = "owner_id")
    Owner owner;
  }

  @Entity
  @Table(name = "orm_e_m2m")
  public static class M2mOwner {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @ManyToMany List<Ref> refs = new ArrayList<>();
  }

  @Entity
  @Table(name = "orm_e_bad_o2m")
  public static class BadO2m {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @OneToMany(mappedBy = "nope")
    List<Child> items = new ArrayList<>();
  }

  @Entity
  @Table(name = "orm_e_bad_m2m")
  public static class BadM2m {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @ManyToMany(mappedBy = "nope")
    List<Ref> refs = new ArrayList<>();
  }

  @Entity
  @Table(name = "orm_e_bad_o2o")
  public static class BadO2o {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @OneToOne(mappedBy = "nope")
    Ref ref;
  }

  @Entity
  @Table(name = "orm_e_nomap")
  public static class NoMappedO2m {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @OneToMany List<Child> items = new ArrayList<>();
  }

  @Entity
  @Table(name = "orm_e_seq")
  public static class SeqId {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE)
    Long id;
  }

  @Entity
  @Table(name = "orm_e_assigned")
  public static class AssignedNull {
    @Id Long id;
  }

  @Entity
  @Table(name = "orm_e_short")
  public static class ShortGen {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Short id;
  }

  @Entity
  @Table(name = "orm_e_int")
  public static class IntId {
    @Id int id;
    String name;
  }

  @Entity
  @Table(name = "orm_e_str")
  public static class StrId {
    @Id String id;
    String name;
  }

  @Entity
  @Table(name = "orm_e_double")
  public static class DoubleId {
    @Id Double id;
  }

  @Entity
  @Table(name = "orm_e_vstr")
  public static class VersionString {
    @Id Long id;
    @Version String version;
    String name;
  }

  @Entity
  @Table(name = "orm_e_vshort")
  public static class VersionShort {
    @Id Long id;
    @Version Short version;
    String name;
  }

  @Entity
  @Table(name = "orm_e_ca")
  public static class CycleA {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @ManyToOne
    @JoinColumn(name = "b_id")
    CycleB b;
  }

  @Entity
  @Table(name = "orm_e_cb")
  public static class CycleB {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @ManyToOne
    @JoinColumn(name = "a_id")
    CycleA a;
  }

  @Entity
  @Table(name = "orm_e_life")
  public static class LifeError {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @PostPersist
    void fail() {
      throw new AssertionError("callback");
    }
  }

  private DataAccess data;
  private EntityManagerFactory emf;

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
    data = JdbcDataAccess.create(MySqlDataSources.create(url, user, password));
    String[] tables = {
      "orm_e_ref",
      "orm_e_owner",
      "orm_e_child",
      "orm_e_m2m",
      "orm_e_m2m_refs",
      "orm_e_bad_o2m",
      "orm_e_bad_m2m",
      "orm_e_bad_o2o",
      "orm_e_nomap",
      "orm_e_seq",
      "orm_e_assigned",
      "orm_e_short",
      "orm_e_int",
      "orm_e_str",
      "orm_e_double",
      "orm_e_vstr",
      "orm_e_vshort",
      "orm_e_ca",
      "orm_e_cb",
      "orm_e_life"
    };
    for (String t : tables) data.sql().execute("DROP TABLE IF EXISTS " + t);
    data.sql()
        .execute(
            "CREATE TABLE orm_e_ref (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(100))");
    data.sql()
        .execute(
            "CREATE TABLE orm_e_owner (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(100))");
    data.sql()
        .execute(
            "CREATE TABLE orm_e_child (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(100), owner_id BIGINT)");
    data.sql().execute("CREATE TABLE orm_e_m2m (id BIGINT AUTO_INCREMENT PRIMARY KEY)");
    data.sql().execute("CREATE TABLE orm_e_m2m_refs (orm_e_m2m_id BIGINT, target_id BIGINT)");
    data.sql().execute("CREATE TABLE orm_e_bad_o2m (id BIGINT AUTO_INCREMENT PRIMARY KEY)");
    data.sql().execute("CREATE TABLE orm_e_bad_m2m (id BIGINT AUTO_INCREMENT PRIMARY KEY)");
    data.sql().execute("CREATE TABLE orm_e_bad_o2o (id BIGINT AUTO_INCREMENT PRIMARY KEY)");
    data.sql().execute("CREATE TABLE orm_e_nomap (id BIGINT AUTO_INCREMENT PRIMARY KEY)");
    data.sql().execute("CREATE TABLE orm_e_seq (id BIGINT AUTO_INCREMENT PRIMARY KEY)");
    data.sql().execute("CREATE TABLE orm_e_assigned (id BIGINT PRIMARY KEY)");
    data.sql().execute("CREATE TABLE orm_e_short (id SMALLINT AUTO_INCREMENT PRIMARY KEY)");
    data.sql().execute("CREATE TABLE orm_e_int (id INT PRIMARY KEY, name VARCHAR(100))");
    data.sql().execute("CREATE TABLE orm_e_str (id VARCHAR(64) PRIMARY KEY, name VARCHAR(100))");
    data.sql().execute("CREATE TABLE orm_e_double (id DOUBLE PRIMARY KEY)");
    data.sql()
        .execute(
            "CREATE TABLE orm_e_vstr (id BIGINT PRIMARY KEY, version VARCHAR(64), name VARCHAR(100))");
    data.sql()
        .execute(
            "CREATE TABLE orm_e_vshort (id BIGINT PRIMARY KEY, version SMALLINT, name VARCHAR(100))");
    data.sql().execute("CREATE TABLE orm_e_ca (id BIGINT AUTO_INCREMENT PRIMARY KEY, b_id BIGINT)");
    data.sql().execute("CREATE TABLE orm_e_cb (id BIGINT AUTO_INCREMENT PRIMARY KEY, a_id BIGINT)");
    data.sql().execute("CREATE TABLE orm_e_life (id BIGINT AUTO_INCREMENT PRIMARY KEY)");
    emf =
        EntityManagerFactory.builder(data, MySqlDialect.INSTANCE)
            .metadataRegistry(new EntityMetadataRegistry())
            .build();
  }

  @AfterEach
  void tearDown() {
    data.close();
  }

  private Long seedRef(String name) {
    long[] id = new long[1];
    emf.inTransaction(
        em -> {
          Ref r = new Ref();
          r.name = name;
          em.persist(r);
          em.flush();
          id[0] = r.id;
          return null;
        });
    return id[0];
  }

  @Test
  void persistFindReferenceRefreshAndLockEdges() {
    emf.inTransaction(
        em -> {
          assertThrows(PersistenceException.class, () -> em.metadata(String.class));
          assertNotNull(em.metadata(Ref.class));
          assertThrows(NullPointerException.class, () -> em.setFlushMode(null));
          Ref r = new Ref();
          r.name = "a";
          em.persist(r);
          em.flush();
          assertSame(r, em.find(Ref.class, r.id));
          assertSame(r, em.find(Ref.class, r.id, LockModeType.PESSIMISTIC_READ));
          AssignedNull a1 = new AssignedNull();
          a1.id = 1L;
          em.persist(a1);
          em.flush();
          AssignedNull dup = new AssignedNull();
          dup.id = 1L;
          assertThrows(PersistenceException.class, () -> em.persist(dup));
          em.remove(r);
          assertThrows(PersistenceException.class, () -> em.persist(r));
          return null;
        });

    Long refId = seedRef("b");
    emf.inTransaction(
        em -> {
          em.getReference(Ref.class, 999999L);
          return null;
        });
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  em.getReference(Ref.class, 999999L).describe();
                  em.flush();
                  return null;
                }));
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  Ref loaded = em.find(Ref.class, refId);
                  em.sql().update("DELETE FROM orm_e_ref WHERE id = ?", refId);
                  em.refresh(loaded);
                  return null;
                }));
    Long refId2 = seedRef("c");
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  Ref loaded = em.find(Ref.class, refId2);
                  em.sql().update("DELETE FROM orm_e_ref WHERE id = ?", refId2);
                  em.lock(loaded, LockModeType.PESSIMISTIC_WRITE);
                  return null;
                }));
  }

  @Test
  void unsavedRelationCycleGeneratedIdAndAssignedIdErrors() {
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  Child child = new Child();
                  child.name = "c";
                  child.owner = new Owner();
                  em.persist(child);
                  em.flush();
                  return null;
                }));
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  CycleA a = new CycleA();
                  CycleB b = new CycleB();
                  a.b = b;
                  b.a = a;
                  em.persist(a);
                  em.persist(b);
                  em.flush();
                  return null;
                }));
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  SeqId s = new SeqId();
                  em.persist(s);
                  em.flush();
                  return null;
                }));
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  AssignedNull a = new AssignedNull();
                  em.persist(a);
                  em.flush();
                  return null;
                }));
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  ShortGen s = new ShortGen();
                  em.persist(s);
                  em.flush();
                  return null;
                }));
  }

  @Test
  void idTypeConversionsAndVersionTypes() {
    emf.inTransaction(
        em -> {
          IntId i = new IntId();
          i.id = 5;
          i.name = "n";
          em.persist(i);
          StrId s = new StrId();
          s.id = "s1";
          s.name = "str";
          em.persist(s);
          DoubleId d = new DoubleId();
          d.id = 1.5;
          em.persist(d);
          em.flush();
          assertEquals("n", em.find(IntId.class, "5").name);
          assertEquals("str", em.find(StrId.class, "s1").name);
          assertEquals(1.5, em.find(DoubleId.class, 1.5).id);
          assertThrows(PersistenceException.class, () -> em.find(DoubleId.class, "1.5"));
          return null;
        });

    data.sql().execute("INSERT INTO orm_e_vshort (id, version, name) VALUES (1, 0, 'a')");
    emf.inTransaction(
        em -> {
          VersionShort v = em.find(VersionShort.class, 1L);
          v.name = "b";
          em.flush();
          assertEquals((short) 1, v.version);
          return null;
        });

    data.sql().execute("INSERT INTO orm_e_vstr (id, version, name) VALUES (2, 'v1', 'a')");
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  VersionString v = em.find(VersionString.class, 2L);
                  v.name = "b";
                  em.flush();
                  return null;
                }));
  }

  @Test
  void malformedRelationsAndLazySetAndUnsavedManyToMany() {
    // OneToMany requires mappedBy
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  NoMappedO2m e = new NoMappedO2m();
                  em.persist(e);
                  em.flush();
                  em.clear();
                  NoMappedO2m loaded = em.find(NoMappedO2m.class, e.id);
                  loaded.items.size();
                  return null;
                }));
    // mappedBy unknown column
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  BadO2m e = new BadO2m();
                  em.persist(e);
                  em.flush();
                  em.clear();
                  BadO2m loaded = em.find(BadO2m.class, e.id);
                  loaded.items.size();
                  return null;
                }));
    // invalid mappedBy ManyToMany
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  BadM2m e = new BadM2m();
                  em.persist(e);
                  em.flush();
                  em.clear();
                  BadM2m loaded = em.find(BadM2m.class, e.id);
                  loaded.refs.size();
                  return null;
                }));
    // invalid mappedBy OneToOne
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  BadO2o e = new BadO2o();
                  em.persist(e);
                  em.flush();
                  em.clear();
                  em.find(BadO2o.class, e.id);
                  return null;
                }));

    // lazy Set collection and owner detach/refresh paths
    emf.inTransaction(
        em -> {
          Owner owner = new Owner();
          owner.name = "o";
          em.persist(owner);
          em.flush();
          Child child = new Child();
          child.name = "c";
          child.owner = owner;
          em.persist(child);
          return null;
        });
    emf.inTransaction(
        em -> {
          Owner loaded = em.find(Owner.class, 1L);
          assertEquals(1, loaded.children.size());
          em.detach(loaded);
          return null;
        });

    // unsaved many-to-many target
    Long refId = seedRef("r");
    assertThrows(
        PersistenceException.class,
        () ->
            emf.inTransaction(
                em -> {
                  M2mOwner m = new M2mOwner();
                  Ref newRef = new Ref();
                  newRef.name = "unsaved";
                  m.refs.add(newRef);
                  em.persist(m);
                  em.flush();
                  return null;
                }));
    emf.inTransaction(
        em -> {
          M2mOwner m = new M2mOwner();
          m.refs.add(em.find(Ref.class, refId));
          em.persist(m);
          em.flush();
          return null;
        });
  }

  @Test
  void lifecycleErrorPropagates() {
    AssertionError error =
        assertThrows(
            AssertionError.class,
            () ->
                emf.inTransaction(
                    em -> {
                      LifeError e = new LifeError();
                      em.persist(e);
                      em.flush();
                      return null;
                    }));
    assertEquals("callback", error.getMessage());
  }
}
