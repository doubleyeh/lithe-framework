package io.lithe.data.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.data.DataTimeoutException;
import io.lithe.data.MappingException;
import io.lithe.data.NonUniqueResultException;
import io.lithe.data.ParameterBinder;
import io.lithe.data.SqlExecutionException;
import io.lithe.data.SqlParameter;
import io.lithe.data.TransactionDefinition;
import io.lithe.data.TransactionException;
import io.lithe.data.TransactionIsolation;
import io.lithe.data.TypeHandler;
import io.lithe.data.TypeHandlerRegistry;
import io.lithe.data.dialect.mysql.MySqlDataSources;
import io.lithe.data.mapping.DtoColumn;
import io.lithe.data.mapping.DtoMappers;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MysqlDataAccessTest {

  private static String url;
  private static String user;
  private static String password;

  private TrackingDataSource tracking;
  private JdbcDataAccess data;
  private String table;

  enum Status {
    ACTIVE,
    INACTIVE
  }

  record Tag(String value) {}

  record UserRow(
      long id,
      String name,
      BigDecimal amount,
      Boolean active,
      LocalDate createdDate,
      LocalTime createdTime,
      LocalDateTime createdAt,
      Instant ts,
      UUID uid,
      Status status,
      Tag tag,
      String note) {}

  record UserDto(
      @DtoColumn("id") long id, String name, @DtoColumn("created_date") LocalDate createdDate) {}

  static final class StopStreaming extends RuntimeException {}

  @BeforeAll
  static void loadEnvironment() {
    url = System.getenv("LITHE_TEST_MYSQL_URL");
    user = System.getenv("LITHE_TEST_MYSQL_USER");
    password = System.getenv("LITHE_TEST_MYSQL_PASSWORD");
    Assumptions.assumeTrue(
        url != null && !url.isBlank() && user != null,
        "Set LITHE_TEST_MYSQL_URL, LITHE_TEST_MYSQL_USER and LITHE_TEST_MYSQL_PASSWORD for MySQL integration tests");
    if (password == null) password = "";
  }

  @BeforeEach
  void setUp() {
    DataSource delegate = MySqlDataSources.create(url, user, password);
    tracking = new TrackingDataSource(delegate);
    TypeHandlerRegistry registry =
        new TypeHandlerRegistry()
            .register(
                Tag.class,
                new TypeHandler<>() {
                  @Override
                  public Tag read(io.lithe.data.ResultRow row, String column) {
                    return new Tag(row.getString(column));
                  }

                  @Override
                  public void bind(ParameterBinder binder, Tag value) {
                    binder.bind(value.value());
                  }
                });
    data = JdbcDataAccess.builder(tracking).fetchSize(64).typeHandlers(registry).build();
    table = "lithe_it_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    data.sql()
        .execute(
            "CREATE TABLE "
                + table
                + " ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "name VARCHAR(100), note VARCHAR(50), amount DECIMAL(12,2), active BOOLEAN, "
                + "created_date DATE, created_time TIME(3), created_at DATETIME(3), ts TIMESTAMP(3) NULL, "
                + "uid VARCHAR(36), status VARCHAR(20), tag VARCHAR(30))");
    tracking.reset();
  }

  @AfterEach
  void tearDown() {
    try {
      if (data != null) {
        data.sql().execute("DROP TABLE IF EXISTS " + table);
        data.close();
      }
    } finally {
      tracking = null;
      data = null;
    }
  }

  private long count() {
    return data.queryForLong("SELECT COUNT(*) FROM " + table);
  }

  private void assertBalanced() {
    assertEquals(tracking.opened(), tracking.closed(), "connection leak detected");
  }

  @Test
  void executesCrudNamedGeneratedKeysBatchTypesAndDtoMapping() {
    UUID uuid = UUID.randomUUID();
    Instant instant = Instant.parse("2026-01-02T03:04:05Z");
    long id =
        data.insert(
            "INSERT INTO "
                + table
                + " (name, note, amount, active, created_date, created_time, created_at, ts, uid, status, tag) "
                + "VALUES (?,?,?,?,?,?,?,?,?,?,?)",
            "alice",
            SqlParameter.ofNull(Types.VARCHAR),
            new BigDecimal("123.45"),
            true,
            LocalDate.of(2026, 1, 2),
            LocalTime.of(3, 4, 5),
            LocalDateTime.of(2026, 1, 2, 3, 4, 5),
            instant,
            uuid,
            Status.ACTIVE,
            new Tag("t1"));
    assertTrue(id > 0);

    UserRow row =
        data.queryOne(
                "SELECT * FROM " + table + " WHERE id = ?",
                rs ->
                    new UserRow(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getBigDecimal("amount"),
                        rs.getBoolean("active"),
                        rs.getLocalDate("created_date"),
                        rs.getLocalTime("created_time"),
                        rs.getLocalDateTime("created_at"),
                        rs.getInstant("ts"),
                        rs.getUuid("uid"),
                        rs.get("status", Status.class),
                        rs.get("tag", Tag.class),
                        rs.getString("note")),
                id)
            .orElseThrow();
    assertEquals("alice", row.name());
    assertEquals(new BigDecimal("123.45"), row.amount());
    assertTrue(row.active());
    assertEquals(LocalDate.of(2026, 1, 2), row.createdDate());
    assertEquals(LocalTime.of(3, 4, 5), row.createdTime());
    assertEquals(LocalDateTime.of(2026, 1, 2, 3, 4, 5), row.createdAt());
    assertEquals(instant, row.ts());
    assertEquals(uuid, row.uid());
    assertEquals(Status.ACTIVE, row.status());
    assertEquals(new Tag("t1"), row.tag());
    assertNull(row.note());

    UserDto dto =
        data.queryOne(
                "SELECT * FROM " + table + " WHERE id = ?", DtoMappers.record(UserDto.class), id)
            .orElseThrow();
    assertEquals(id, dto.id());
    assertEquals("alice", dto.name());
    assertEquals(LocalDate.of(2026, 1, 2), dto.createdDate());

    long namedId =
        data.insertNamed(
            "INSERT INTO "
                + table
                + " (name, amount, active, status) VALUES (:name, :amount, :active, :status)",
            Map.of(
                "name",
                "bob",
                "amount",
                new BigDecimal("5.00"),
                "active",
                false,
                "status",
                Status.INACTIVE));
    assertEquals(2L, count());
    assertTrue(namedId > id);

    List<String> parsed =
        data.queryOneNamed(
                "SELECT :id AS id, ':literal' AS lit, 'it\\'s :no' AS quoted /* :comment */ FROM dual",
                rs -> List.of(rs.getString("id"), rs.getString("lit"), rs.getString("quoted")),
                Map.of("id", 7))
            .orElseThrow();
    assertEquals(List.of("7", ":literal", "it's :no"), parsed);

    assertEquals(
        1,
        data.updateNamed(
            "UPDATE " + table + " SET name = :name WHERE id = :id",
            Map.of("name", "alice2", "id", id)));
    assertEquals(
        "alice2",
        data.queryOne("SELECT name FROM " + table + " WHERE id = ?", rs -> rs.getString("name"), id)
            .orElseThrow());
    assertEquals(1, data.update("DELETE FROM " + table + " WHERE id = ?", namedId));

    List<Object[]> batch = new ArrayList<>();
    for (int i = 0; i < 3; i++) batch.add(new Object[] {"batch-" + i});
    int[] counts = data.batchUpdate("INSERT INTO " + table + " (name) VALUES (?)", batch);
    assertEquals(3, counts.length);
    for (int batchCount : counts) {
      assertTrue(batchCount == 1 || batchCount == java.sql.Statement.SUCCESS_NO_INFO);
    }
    assertEquals(4L, count());
    assertEquals(
        List.of("alice2", "batch-0", "batch-1", "batch-2"),
        data.query("SELECT name FROM " + table + " ORDER BY id", rs -> rs.getString("name")));
    assertEquals(4, data.list("SELECT name FROM " + table, rs -> rs.getString("name")).size());
    assertEquals(
        "batch-1",
        data.queryOne(
                "SELECT name FROM " + table + " WHERE name = ?",
                rs -> rs.getString("name"),
                "batch-1")
            .orElseThrow());
    assertTrue(
        data.queryOne("SELECT name FROM " + table + " WHERE id = ?", rs -> rs.getString("name"), -1)
            .isEmpty());
    assertThrows(
        NonUniqueResultException.class,
        () -> data.queryOne("SELECT name FROM " + table, rs -> rs.getString("name")));
    assertThrows(
        MappingException.class,
        () -> data.query("SELECT name FROM " + table, rs -> rs.getString("missing_column")));
    assertEquals(Optional.empty(), data.queryScalar("SELECT NULL"));
    assertEquals(
        "x", data.queryScalar("SELECT ?", SqlParameter.of("x", Types.VARCHAR)).orElseThrow());
    assertBalanced();
  }

  @Test
  void streamsRowsLazilyReleasesOnEarlyExitErrorAndConcurrency() throws Exception {
    List<Object[]> batch = new ArrayList<>();
    for (int i = 0; i < 300; i++) batch.add(new Object[] {"u" + i});
    data.batchUpdate("INSERT INTO " + table + " (name) VALUES (?)", batch);
    tracking.reset();

    try (Stream<String> stream =
        data.stream("SELECT name FROM " + table + " ORDER BY id", rs -> rs.getString("name"))) {
      assertEquals(List.of("u0", "u1", "u2"), stream.limit(3).toList());
    }
    assertBalanced();

    try (Stream<String> stream =
        data.stream("SELECT name FROM " + table + " ORDER BY id", rs -> rs.getString("name"))) {
      var iterator = stream.iterator();
      assertEquals("u0", iterator.next());
      assertEquals("u1", iterator.next());
    }
    assertBalanced();

    AtomicInteger visited = new AtomicInteger();
    assertEquals(300, data.query("SELECT name FROM " + table, rs -> rs.getString("name")).size());
    data.forEach(
        "SELECT name FROM " + table + " ORDER BY id",
        rs -> rs.getString("name"),
        value -> visited.incrementAndGet());
    assertEquals(300, visited.get());
    assertBalanced();

    AtomicInteger early = new AtomicInteger();
    assertThrows(
        StopStreaming.class,
        () ->
            data.forEach(
                "SELECT name FROM " + table + " ORDER BY id",
                rs -> rs.getString("name"),
                value -> {
                  if (early.incrementAndGet() == 5) throw new StopStreaming();
                }));
    assertEquals(5, early.get());
    assertBalanced();

    assertThrows(
        MappingException.class,
        () -> {
          try (Stream<String> stream =
              data.stream(
                  "SELECT name FROM " + table + " ORDER BY id",
                  rs -> {
                    throw new MappingException("mapper boom");
                  })) {
            stream.findFirst();
          }
        });
    assertBalanced();

    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<Integer>> futures = new ArrayList<>();
      for (int i = 0; i < 4; i++) {
        futures.add(
            executor.submit(
                () -> {
                  try (Stream<String> stream =
                      data.stream(
                          "SELECT name FROM " + table + " ORDER BY id",
                          rs -> rs.getString("name"))) {
                    return stream.limit(25).toList().size();
                  }
                }));
      }
      for (Future<Integer> future : futures) {
        assertEquals(25, future.get(10, TimeUnit.SECONDS));
      }
    }
    assertBalanced();
  }

  @Test
  void enforcesTransactionCommitRollbackPropagationIsolationAndTimeout() {
    data.transaction()
        .required(
            session -> session.update("INSERT INTO " + table + " (name) VALUES (?)", "tx-commit"));
    assertEquals(1L, count());

    IllegalStateException boom =
        assertThrows(
            IllegalStateException.class,
            () ->
                data.transaction()
                    .required(
                        session -> {
                          session.update(
                              "INSERT INTO " + table + " (name) VALUES (?)", "tx-rollback");
                          throw new IllegalStateException("rollback-me");
                        }));
    assertEquals("rollback-me", boom.getMessage());
    assertEquals(1L, count());

    TransactionException checked =
        assertThrows(
            TransactionException.class,
            () ->
                data.transaction()
                    .required(
                        session -> {
                          session.update(
                              "INSERT INTO " + table + " (name) VALUES (?)", "tx-checked");
                          throw new IOException("checked-failure");
                        }));
    assertTrue(checked.getCause() instanceof IOException);
    assertEquals(1L, count());

    IllegalStateException outerFailure =
        assertThrows(
            IllegalStateException.class,
            () ->
                data.transaction()
                    .required(
                        session -> {
                          session.update("INSERT INTO " + table + " (name) VALUES (?)", "outer");
                          data.transaction()
                              .requiresNew(
                                  inner -> {
                                    inner.update(
                                        "INSERT INTO " + table + " (name) VALUES (?)", "inner-new");
                                    return null;
                                  });
                          throw new IllegalStateException("rollback outer");
                        }));
    assertEquals("rollback outer", outerFailure.getMessage());
    assertEquals(2L, count());
    assertEquals(
        1L, data.queryForLong("SELECT COUNT(*) FROM " + table + " WHERE name = 'inner-new'"));

    TransactionException rollbackOnly =
        assertThrows(
            TransactionException.class,
            () ->
                data.transaction()
                    .required(
                        session -> {
                          session.update(
                              "INSERT INTO " + table + " (name) VALUES (?)", "rollback-only");
                          try {
                            data.transaction()
                                .required(
                                    inner -> {
                                      inner.update(
                                          "INSERT INTO " + table + " (name) VALUES (?)",
                                          "nested-fail");
                                      throw new IllegalStateException("inner");
                                    });
                          } catch (IllegalStateException ignored) {
                          }
                          return null;
                        }));
    assertTrue(rollbackOnly.getMessage().contains("rollback-only"));
    assertEquals(2L, count());

    assertThrows(TransactionException.class, () -> data.transaction().mandatory(session -> null));
    assertEquals(
        "OK",
        data.transaction().never(session -> session.queryScalar("SELECT 'OK'").orElseThrow()));
    assertThrows(
        TransactionException.class,
        () ->
            data.transaction()
                .required(
                    session -> {
                      data.transaction().never(inner -> null);
                      return null;
                    }));
    assertEquals(
        "READ-COMMITTED",
        data.transaction()
            .execute(
                TransactionDefinition.builder()
                    .isolation(TransactionIsolation.READ_COMMITTED)
                    .build(),
                session ->
                    session.queryOne(
                        "SELECT @@session.transaction_isolation", rs -> rs.getString(1)))
            .orElseThrow());
    assertEquals(
        "OK",
        data.transaction()
            .required(
                session ->
                    data.transaction()
                        .mandatory(inner -> inner.queryScalar("SELECT 'OK'").orElseThrow())));

    assertThrows(
        DataTimeoutException.class,
        () ->
            data.transaction()
                .execute(
                    TransactionDefinition.builder().timeout(Duration.ofSeconds(1)).build(),
                    session -> {
                      session.queryForLong("SELECT SLEEP(3)");
                      return null;
                    }));
    assertEquals(2L, count());
    assertBalanced();
  }

  @Test
  void releasesResourcesWhenVirtualThreadTransactionsWriteConcurrently() throws Exception {
    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<Long>> futures = new ArrayList<>();
      for (int i = 0; i < 8; i++) {
        final int index = i;
        futures.add(
            executor.submit(
                () ->
                    data.transaction()
                        .required(
                            session -> {
                              long id =
                                  session.insert(
                                      "INSERT INTO " + table + " (name) VALUES (?)", "vt-" + index);
                              Thread.sleep(15);
                              return id;
                            })));
      }
      for (Future<Long> future : futures) {
        assertTrue(future.get(10, TimeUnit.SECONDS) > 0);
      }
    }
    assertEquals(8L, count());
    assertBalanced();
  }

  @Test
  void translatesInvalidQueryAndConnectionFailure() {
    SqlExecutionException sqlError =
        assertThrows(
            SqlExecutionException.class,
            () -> data.query("SELECT * FROM missing_table_xyz", rs -> 1));
    assertEquals("42S02", sqlError.sqlState());
    assertNotNull(sqlError.getCause());

    JdbcDataAccess closed = JdbcDataAccess.create(tracking);
    closed.close();
    assertThrows(SqlExecutionException.class, () -> closed.queryForLong("SELECT 1"));

    String missingDbUrl = url.replaceAll("/[^/?]+(\\?|$)", "/lithe_missing_db$1");
    DataSource bad = MySqlDataSources.create(missingDbUrl, user, password);
    JdbcDataAccess badData = JdbcDataAccess.create(bad);
    try {
      SqlExecutionException failure =
          assertThrows(SqlExecutionException.class, () -> badData.queryForLong("SELECT 1"));
      assertNotNull(failure.getCause());
    } finally {
      badData.close();
    }
  }

  private static final class TrackingDataSource implements DataSource {
    private final DataSource delegate;
    private final AtomicInteger opened = new AtomicInteger();
    private final AtomicInteger closed = new AtomicInteger();
    private final AtomicBoolean closedOnce = new AtomicBoolean();

    private TrackingDataSource(DataSource delegate) {
      this.delegate = delegate;
    }

    private void reset() {
      opened.set(0);
      closed.set(0);
    }

    private int opened() {
      return opened.get();
    }

    private int closed() {
      return closed.get();
    }

    @Override
    public Connection getConnection() throws SQLException {
      return wrap(delegate.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
      return wrap(delegate.getConnection(username, password));
    }

    private Connection wrap(Connection physical) {
      opened.incrementAndGet();
      AtomicBoolean closedFlag = new AtomicBoolean();
      return (Connection)
          Proxy.newProxyInstance(
              Connection.class.getClassLoader(),
              new Class<?>[] {Connection.class},
              (proxy, method, args) -> {
                String name = method.getName();
                if (name.equals("close")) {
                  if (closedFlag.compareAndSet(false, true)) {
                    closed.incrementAndGet();
                    physical.close();
                  }
                  return null;
                }
                if (name.equals("isClosed")) {
                  return closedFlag.get() || physical.isClosed();
                }
                if (name.equals("equals")) return proxy == args[0];
                if (name.equals("hashCode")) return System.identityHashCode(proxy);
                if (name.equals("toString")) return "TrackingConnection[" + physical + "]";
                try {
                  return method.invoke(physical, args);
                } catch (InvocationTargetException ex) {
                  Throwable target = ex.getTargetException();
                  if (target instanceof SQLException sqlEx) throw sqlEx;
                  if (target instanceof RuntimeException runtime) throw runtime;
                  if (target instanceof Error error) throw error;
                  throw new SQLException(target);
                }
              });
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
      return delegate.getLogWriter();
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
      delegate.setLogWriter(out);
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
      delegate.setLoginTimeout(seconds);
    }

    @Override
    public int getLoginTimeout() throws SQLException {
      return delegate.getLoginTimeout();
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
      return delegate.getParentLogger();
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
      return delegate.unwrap(iface);
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
      return delegate.isWrapperFor(iface);
    }
  }
}
