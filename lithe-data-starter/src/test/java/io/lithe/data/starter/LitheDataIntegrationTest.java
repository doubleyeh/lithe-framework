package io.lithe.data.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.dialect.mysql.MySqlDataSources;
import io.lithe.data.orm.annotation.Entity;
import io.lithe.data.orm.annotation.GeneratedValue;
import io.lithe.data.orm.annotation.GenerationType;
import io.lithe.data.orm.annotation.Id;
import io.lithe.data.orm.annotation.Table;
import io.lithe.data.query.PageRequest;
import io.lithe.data.query.PageResult;
import io.lithe.data.query.QueryBuilder;
import io.lithe.data.query.SqlQuery;
import io.lithe.data.repository.Repository;
import javax.sql.DataSource;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class LitheDataIntegrationTest {
  private static String url;
  private static String user;
  private static String password;

  @Entity
  @Table(name = "starter_widgets")
  public static class Widget {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    String name;
  }

  @Entity
  @Table(name = "starter_tx_widgets")
  public static class TxWidget {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    String name;
  }

  @BeforeAll
  static void env() {
    url = System.getenv("LITHE_TEST_MYSQL_URL");
    user = System.getenv("LITHE_TEST_MYSQL_USER");
    password = System.getenv("LITHE_TEST_MYSQL_PASSWORD");
    Assumptions.assumeTrue(
        url != null && !url.isBlank() && user != null,
        "Set LITHE_TEST_MYSQL_* env for starter Data test");
    if (password == null) password = "";
  }

  @Test
  void transactionalRepositoryBindsEntityManagerFlushesAndRollsBackWithTransaction() {
    DataSource ds = MySqlDataSources.create(url, user, password);
    try (LitheData data = LitheData.create(ds)) {
      data.dataAccess().sql().execute("DROP TABLE IF EXISTS starter_tx_widgets");
      data.dataAccess()
          .sql()
          .execute(
              "CREATE TABLE starter_tx_widgets (id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                  + " name VARCHAR(100))");
      try {
        data.dataAccess()
            .transaction()
            .required(
                session -> {
                  Repository<TxWidget, Long> repository = data.repository(TxWidget.class);
                  TxWidget widget = new TxWidget();
                  widget.name = "committed";
                  repository.save(widget);
                  assertNotNull(data.currentEntityManager());
                  return null;
                });
        assertEquals(1L, data.dataAccess().queryForLong("SELECT COUNT(*) FROM starter_tx_widgets"));
        assertThrows(
            IllegalStateException.class,
            () ->
                data.dataAccess()
                    .transaction()
                    .required(
                        session -> {
                          Repository<TxWidget, Long> repository = data.repository(TxWidget.class);
                          TxWidget widget = new TxWidget();
                          widget.name = "rolled-back";
                          repository.save(widget);
                          throw new IllegalStateException("rollback");
                        }));
        assertEquals(1L, data.dataAccess().queryForLong("SELECT COUNT(*) FROM starter_tx_widgets"));
        assertThrows(io.lithe.data.PersistenceException.class, () -> data.currentEntityManager());
      } finally {
        data.dataAccess().sql().execute("DROP TABLE IF EXISTS starter_tx_widgets");
      }
    }
  }

  @Test
  void assemblesDataAccessOrmRepositoryAndQueryBuilder() {
    DataSource ds = MySqlDataSources.create(url, user, password);
    try (LitheData data = LitheData.create(ds)) {
      data.dataAccess().sql().execute("DROP TABLE IF EXISTS starter_widgets");
      data.dataAccess()
          .sql()
          .execute(
              "CREATE TABLE starter_widgets (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(100))");
      try {
        data.entityManagerFactory()
            .inTransaction(
                em -> {
                  Repository<Widget, Long> repository = data.repository(em, Widget.class);
                  for (int i = 0; i < 5; i++) {
                    Widget widget = new Widget();
                    widget.name = "w" + i;
                    repository.save(widget);
                  }
                  em.flush();
                  assertEquals(5L, repository.count());
                  PageResult<Widget> page = repository.findAll(new PageRequest(1, 2));
                  assertEquals(5, page.totalElements());
                  assertEquals(2, page.content().size());
                  assertTrue(page.hasNext());
                  Widget first = repository.findAll().get(0);
                  assertTrue(repository.existsById(first.id));
                  assertEquals(first.name, repository.findById(first.id).orElseThrow().name);
                  first.name = "changed";
                  repository.save(first);
                  em.flush();
                  assertEquals("changed", repository.findById(first.id).orElseThrow().name);
                  repository.deleteById(first.id);
                  em.flush();
                  assertEquals(4L, repository.count());
                  assertFalse(repository.existsById(first.id));
                  return null;
                });
        SqlQuery query =
            QueryBuilder.select(data.dialect(), "name")
                .from("starter_widgets")
                .where("name")
                .like("w%")
                .orderByAsc("name")
                .build();
        assertEquals(
            4,
            data.dataAccess()
                .query(query.sql(), row -> row.getString("name"), query.parameters().toArray())
                .size());
      } finally {
        data.dataAccess().sql().execute("DROP TABLE IF EXISTS starter_widgets");
      }
    }
  }
}
