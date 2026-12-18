package io.nova.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.nova.config.Config;
import io.nova.config.ConfigSources;
import io.nova.config.NovaConfigException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JdbcDataTest {

  @Test
  void bindsJdbcConfigAndValidates() {
    String url = "jdbc:h2:mem:" + UUID.randomUUID();
    Config config =
        Config.builder()
            .addSource(
                ConfigSources.programmatic(
                    Map.of(
                        "nova.datasource.url", url,
                        "nova.datasource.username", "sa",
                        "nova.datasource.password", "secret",
                        "nova.datasource.max-pool-size", "4",
                        "nova.datasource.connection-timeout", "5s")))
            .build();
    JdbcConfig jdbc = config.bind(JdbcConfig.class, "nova.datasource");
    assertEquals(url, jdbc.url());
    assertEquals("sa", jdbc.username());
    assertEquals("secret", jdbc.password());
    assertEquals(4, jdbc.maxPoolSize());
    assertEquals(Duration.ofSeconds(5), jdbc.connectionTimeout());

    Config defaults =
        Config.builder()
            .addSource(ConfigSources.programmatic(Map.of("nova.datasource.url", url)))
            .build();
    JdbcConfig bound = defaults.bind(JdbcConfig.class, "nova.datasource");
    assertEquals("", bound.username());
    assertEquals("", bound.password());
    assertEquals(10, bound.maxPoolSize());
    assertEquals(Duration.ofSeconds(30), bound.connectionTimeout());

    Config missing = Config.builder().build();
    NovaConfigException ex =
        assertThrows(
            NovaConfigException.class, () -> missing.bind(JdbcConfig.class, "nova.datasource"));
    assertEquals(NovaConfigException.Reason.MISSING_REQUIRED, ex.reason());
    assertThrows(IllegalArgumentException.class, () -> JdbcConfig.builder().url(" ").build());
  }

  @Test
  void pooledProviderReusesResetsTimesOutAndCloses() throws Exception {
    JdbcConfig config =
        JdbcConfig.builder()
            .url("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1")
            .username("sa")
            .maxPoolSize(2)
            .connectionTimeout(Duration.ofMillis(80))
            .build();
    PooledConnectionProvider provider = new PooledConnectionProvider(config);
    Connection first = provider.getConnection();
    assertEquals(1, provider.activeCount());
    first.setAutoCommit(false);
    first.close();
    assertEquals(0, provider.activeCount());
    assertEquals(1, provider.idleCount());

    Connection second = provider.getConnection();
    assertTrue(second.getAutoCommit());
    assertEquals(1, provider.activeCount());
    Connection third = provider.getConnection();
    assertEquals(2, provider.createdCount());
    NovaDataException exhausted = assertThrows(NovaDataException.class, provider::getConnection);
    assertEquals(NovaDataException.Reason.POOL_EXHAUSTED, exhausted.reason());
    second.close();
    third.close();
    assertEquals(2, provider.idleCount());
    provider.close();
    provider.close();
    NovaDataException closed = assertThrows(NovaDataException.class, provider::getConnection);
    assertEquals(NovaDataException.Reason.POOL_CLOSED, closed.reason());
  }

  @Test
  void jdbcTemplateSupportsPositionalNamedRowMappingAndErrors() throws Exception {
    JdbcConfig config =
        JdbcConfig.builder()
            .url("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1")
            .username("sa")
            .maxPoolSize(4)
            .build();
    try (PooledConnectionProvider provider = new PooledConnectionProvider(config)) {
      JdbcTemplate jdbc = new JdbcTemplate(provider);
      jdbc.update(
          "create table users(id int primary key, name varchar(50) not null, active boolean not null)");
      assertEquals(
          1, jdbc.update("insert into users(id, name, active) values (?, ?, ?)", 1, "alice", true));
      assertEquals(
          1,
          jdbc.updateNamed(
              "insert into users(id, name, active) values (:id, :name, :active)",
              Map.of("id", 2, "name", "bob", "active", false)));

      RowMapper<String> names = resultSet -> resultSet.getString("name");
      List<String> all = jdbc.query("select name from users order by id", names);
      assertEquals(List.of("alice", "bob"), all);
      Optional<String> named =
          jdbc.queryOneNamed(
              "select name from users where id = :id and name = :name",
              names,
              Map.of("id", 2, "name", "bob"));
      assertEquals(Optional.of("bob"), named);
      assertEquals(2L, jdbc.queryForLong("select count(*) from users"));
      assertEquals(
          Optional.empty(), jdbc.queryOne("select name from users where id = ?", names, 99));
      assertThrows(NovaDataException.class, () -> jdbc.queryOne("select name from users", names));

      String literal =
          jdbc.queryOneNamed(
                  "select :v, ':literal' from dual",
                  rs -> rs.getString(1) + "/" + rs.getString(2),
                  Map.of("v", "ok"))
              .orElseThrow();
      assertEquals("ok/:literal", literal);

      NovaDataException sqlError =
          assertThrows(
              NovaDataException.class, () -> jdbc.query("select * from missing_table", rs -> 1));
      assertEquals(NovaDataException.Reason.SQL_ERROR, sqlError.reason());
      assertTrue(sqlError.getCause() instanceof SQLException);

      NovaDataException missingParam =
          assertThrows(
              NovaDataException.class,
              () -> jdbc.queryNamed("select * from users where id = :id", rs -> 1, Map.of()));
      assertEquals(NovaDataException.Reason.NAMED_PARAMETER, missingParam.reason());

      jdbc.execute("update users set active = true where id = 2");
      long active = jdbc.queryForLong("select count(*) from users where active = true");
      assertEquals(2L, active);
      assertTrue(provider.activeCount() == 0);
      assertFalse(jdbc.query("select id from users", rs -> rs.getInt(1)).isEmpty());
    }
  }
}
