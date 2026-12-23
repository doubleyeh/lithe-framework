package io.lithe.data.orm;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.data.DataAccess;
import io.lithe.data.NonUniqueResultException;
import io.lithe.data.PersistenceException;
import io.lithe.data.dialect.mysql.MySqlDataSources;
import io.lithe.data.dialect.mysql.MySqlDialect;
import io.lithe.data.jdbc.JdbcDataAccess;
import io.lithe.data.orm.annotation.Embeddable;
import io.lithe.data.orm.annotation.Embedded;
import io.lithe.data.orm.annotation.Entity;
import io.lithe.data.orm.annotation.FetchType;
import io.lithe.data.orm.annotation.GeneratedValue;
import io.lithe.data.orm.annotation.GenerationType;
import io.lithe.data.orm.annotation.Id;
import io.lithe.data.orm.annotation.JoinColumn;
import io.lithe.data.orm.annotation.ManyToOne;
import io.lithe.data.orm.annotation.Table;
import io.lithe.data.orm.annotation.Version;
import io.lithe.data.orm.metadata.EntityMetadataRegistry;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MysqlOrmQueryEdgeTest {

  private static String url;
  private static String user;
  private static String password;

  @Embeddable
  public static class QAddress {
    String city;
  }

  @Entity
  @Table(name = "orm_q_items")
  public static class QItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    String name;
    Integer age;
    @Version Long version;
    @Embedded QAddress address;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id")
    QParent parent;
  }

  @Entity
  @Table(name = "orm_q_parents")
  public static class QParent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    String name;
  }

  public record QView(Long id, String name) {}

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
    data.sql().execute("DROP TABLE IF EXISTS orm_q_items");
    data.sql().execute("DROP TABLE IF EXISTS orm_q_parents");
    data.sql()
        .execute(
            "CREATE TABLE orm_q_parents (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(100))");
    data.sql()
        .execute(
            "CREATE TABLE orm_q_items (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(100), age INT, version BIGINT, city VARCHAR(100), parent_id BIGINT)");
    emf =
        EntityManagerFactory.builder(data, MySqlDialect.INSTANCE)
            .metadataRegistry(new EntityMetadataRegistry())
            .build();
    emf.inTransaction(
        em -> {
          QParent parent = new QParent();
          parent.name = "Parent";
          em.persist(parent);
          for (int i = 0; i < 4; i++) {
            QItem item = new QItem();
            item.name = "N" + i;
            item.age = 10 * (i + 1);
            item.address = new QAddress();
            item.address.city = i % 2 == 0 ? "X" : "Y";
            if (i < 2) item.parent = parent;
            em.persist(item);
          }
          return null;
        });
  }

  @AfterEach
  void tearDown() {
    data.close();
  }

  @Test
  void operatorsAndPropertyResolution() {
    emf.inTransaction(
        em -> {
          assertEquals(
              1, em.createQuery(QItem.class).compare("name", "eq", "N1").getResultList().size());
          assertEquals(
              1, em.createQuery(QItem.class).compare("name", "=", "N1").getResultList().size());
          assertEquals(
              3, em.createQuery(QItem.class).compare("name", "ne", "N1").getResultList().size());
          assertEquals(
              3, em.createQuery(QItem.class).compare("name", "!=", "N1").getResultList().size());
          assertEquals(
              3, em.createQuery(QItem.class).compare("name", "<>", "N1").getResultList().size());
          assertEquals(
              1, em.createQuery(QItem.class).compare("age", ">", 35).getResultList().size());
          assertEquals(
              1, em.createQuery(QItem.class).compare("age", ">=", 40).getResultList().size());
          assertEquals(
              1, em.createQuery(QItem.class).compare("age", "<", 20).getResultList().size());
          assertEquals(
              2, em.createQuery(QItem.class).compare("age", "<=", 20).getResultList().size());
          assertEquals(
              4, em.createQuery(QItem.class).compare("name", "like", "N%").getResultList().size());
          assertEquals(
              2,
              em.createQuery(QItem.class)
                  .compare("age", "between", List.of(15, 35))
                  .getResultList()
                  .size());
          assertEquals(
              1, em.createQuery(QItem.class).in("age", List.of(40)).getResultList().size());
          assertEquals(2, em.createQuery(QItem.class).isNull("parent").getResultList().size());
          assertEquals(
              2,
              em.createQuery(QItem.class)
                  .where("name", "N0")
                  .or("name", "N1")
                  .getResultList()
                  .size());
          assertEquals(4, em.createQuery(QItem.class).where("version", 0L).getResultList().size());
          assertEquals(
              2, em.createQuery(QItem.class).where("address.city", "X").getResultList().size());
          assertEquals(2, em.createQuery(QItem.class).where("parent", 1L).getResultList().size());
          assertEquals(1, em.createQuery(QItem.class).where("name", "N0").count());

          assertThrows(
              PersistenceException.class,
              () ->
                  em.createQuery(QItem.class)
                      .compare("age", "between", List.of(1))
                      .getResultList());
          assertThrows(
              PersistenceException.class,
              () -> em.createQuery(QItem.class).compare("age", "weird", 1).getResultList());
          assertThrows(
              PersistenceException.class,
              () -> em.createQuery(QItem.class).where(" ", "x").getResultList());
          assertThrows(
              PersistenceException.class,
              () -> em.createQuery(QItem.class).where("unknown", "x").getResultList());
          assertThrows(PersistenceException.class, () -> em.createQuery(QItem.class).fetch(" "));
          assertThrows(
              PersistenceException.class, () -> em.createQuery(QItem.class).joinFetch(" "));
          assertThrows(
              PersistenceException.class,
              () -> em.createQuery(QItem.class).joinFetch("unknown").getResultList());
          assertThrows(
              PersistenceException.class,
              () -> em.createQuery(QItem.class).joinFetch("children").getResultList());

          List<QItem> fetched =
              em.createQuery(QItem.class).fetch("parent").where("name", "N0").getResultList();
          assertEquals(1, fetched.size());
          List<QItem> joined =
              em.createQuery(QItem.class).joinFetch("parent").where("parent", 1L).getResultList();
          assertEquals(2, joined.size());
          assertNotNull(joined.get(0).parent.name);

          List<QView> views =
              em.createQuery(QItem.class).where("name", "N0").getResultList(QView.class);
          assertEquals(1, views.size());
          assertEquals("N0", views.get(0).name());
          assertThrows(
              NonUniqueResultException.class,
              () -> em.createQuery(QItem.class).compare("name", "like", "N%").getSingleResult());
          assertTrue(
              em.createQuery(QItem.class).where("name", "missing").getSingleResult().isEmpty());
          return null;
        });
  }
}
