package io.nova.data.starter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.nova.data.dialect.mysql.MySqlDataSources;
import io.nova.data.orm.annotation.Entity;
import io.nova.data.orm.annotation.GeneratedValue;
import io.nova.data.orm.annotation.GenerationType;
import io.nova.data.orm.annotation.Id;
import io.nova.data.orm.annotation.Table;
import io.nova.data.query.PageRequest;
import io.nova.data.query.PageResult;
import io.nova.data.query.QueryBuilder;
import io.nova.data.query.SqlQuery;
import io.nova.data.repository.Repository;
import javax.sql.DataSource;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class NovaDataIntegrationTest {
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

  @BeforeAll
  static void env() {
    url = System.getenv("NOVA_TEST_MYSQL_URL");
    user = System.getenv("NOVA_TEST_MYSQL_USER");
    password = System.getenv("NOVA_TEST_MYSQL_PASSWORD");
    Assumptions.assumeTrue(
        url != null && !url.isBlank() && user != null,
        "Set NOVA_TEST_MYSQL_* env for starter Data test");
    if (password == null) password = "";
  }

  @Test
  void assemblesDataAccessOrmRepositoryAndQueryBuilder() {
    DataSource ds = MySqlDataSources.create(url, user, password);
    try (NovaData data = NovaData.create(ds)) {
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
