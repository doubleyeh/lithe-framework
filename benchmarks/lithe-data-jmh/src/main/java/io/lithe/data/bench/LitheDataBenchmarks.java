package io.lithe.data.bench;

import io.lithe.data.DataAccess;
import io.lithe.data.RowMapper;
import io.lithe.data.SqlOperations;
import io.lithe.data.dialect.mysql.MySqlDataSources;
import io.lithe.data.dialect.mysql.MySqlDialect;
import io.lithe.data.jdbc.JdbcDataAccess;
import io.lithe.data.orm.EntityManager;
import io.lithe.data.orm.EntityManagerFactory;
import io.lithe.data.orm.annotation.Entity;
import io.lithe.data.orm.annotation.FetchType;
import io.lithe.data.orm.annotation.GeneratedValue;
import io.lithe.data.orm.annotation.GenerationType;
import io.lithe.data.orm.annotation.Id;
import io.lithe.data.orm.annotation.JoinColumn;
import io.lithe.data.orm.annotation.ManyToOne;
import io.lithe.data.orm.annotation.OneToMany;
import io.lithe.data.orm.annotation.Table;
import io.lithe.data.orm.annotation.Version;
import io.lithe.data.pool.LitheConnectionPool;
import io.lithe.data.pool.PoolConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;

/**
 * End-to-end benchmarks over real MySQL. Connection settings are read from LITHE_BENCH_MYSQL_* (or
 * LITHE_TEST_MYSQL_* when benchmark-specific values are absent).
 */
@BenchmarkMode({Mode.Throughput, Mode.AverageTime, Mode.SampleTime})
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@State(Scope.Benchmark)
@Fork(
    value = 1,
    jvmArgsAppend = {"-Xms512m", "-Xmx512m"})
@Warmup(iterations = 2, time = 1)
@Measurement(iterations = 3, time = 1)
public class LitheDataBenchmarks {

  private static final int BATCH_INSERT_ROWS = 100;
  private static final int BATCH_RELATION_OWNERS = 100;
  private static final int CHILDREN_PER_OWNER = 2;

  @Param({"1000", "10000"})
  public int rows;

  private DataSource rawDataSource;
  private LitheConnectionPool pool;
  private DataAccess data;
  private EntityManagerFactory emf;
  private EntityManager identityEm;
  private EntityManager dirtyEm;
  private EntityManager queryEm;
  private BenchOwner identityTarget;
  private BenchOwner dirtyTarget;
  private long targetId;
  private long streamLimit;
  private String streamSql;
  private List<Object[]> batchInsertParams;
  private final AtomicLong dirtyCounter = new AtomicLong();

  private static final RowMapper<OwnerDto> OWNER_MAPPER =
      row -> new OwnerDto(row.getLong("id"), row.getString("name"), row.getString("email"));

  @Setup(Level.Trial)
  public void setUp() {
    String url = setting("LITHE_BENCH_MYSQL_URL", "LITHE_TEST_MYSQL_URL");
    String user = setting("LITHE_BENCH_MYSQL_USER", "LITHE_TEST_MYSQL_USER");
    String password = setting("LITHE_BENCH_MYSQL_PASSWORD", "LITHE_TEST_MYSQL_PASSWORD");
    if (url == null || url.isBlank() || user == null) {
      throw new IllegalStateException(
          "Set LITHE_BENCH_MYSQL_URL/USER/PASSWORD (or LITHE_TEST_MYSQL_*) to run benchmarks");
    }
    if (password == null) password = "";

    rawDataSource = MySqlDataSources.create(url, user, password);
    pool = new LitheConnectionPool(rawDataSource, PoolConfig.of(16));
    data = JdbcDataAccess.builder(pool).fetchSize(64).build();
    recreateSchema();
    seed();
    emf = EntityManagerFactory.builder(data, MySqlDialect.INSTANCE).build();
    targetId = rows / 2L;
    identityEm = emf.createEntityManager(data.sql());
    identityTarget = identityEm.find(BenchOwner.class, targetId);
    if (identityTarget == null) throw new IllegalStateException("benchmark seed target missing");
    dirtyEm = emf.createEntityManager(data.sql());
    dirtyTarget = dirtyEm.find(BenchOwner.class, targetId);
    if (dirtyTarget == null) throw new IllegalStateException("benchmark seed target missing");
    queryEm = emf.createEntityManager(data.sql());
    streamLimit = rows;
    streamSql = "SELECT id, name, email FROM bench_owners ORDER BY id LIMIT " + rows;
    batchInsertParams = new ArrayList<>(BATCH_INSERT_ROWS);
    for (int i = 0; i < BATCH_INSERT_ROWS; i++) {
      batchInsertParams.add(new Object[] {"batch-value-" + i});
    }
  }

  private static String setting(String primary, String fallback) {
    String value = System.getenv(primary);
    return value != null && !value.isBlank() ? value : System.getenv(fallback);
  }

  @TearDown(Level.Trial)
  public void tearDown() {
    try {
      closeQuietly(identityEm);
      closeQuietly(dirtyEm);
      closeQuietly(queryEm);
      if (data != null) {
        data.sql().execute("DROP TABLE IF EXISTS bench_children");
        data.sql().execute("DROP TABLE IF EXISTS bench_owners");
        data.sql().execute("DROP TABLE IF EXISTS bench_batch");
        data.sql().execute("DROP TABLE IF EXISTS bench_simple");
      }
    } finally {
      if (data != null) data.close();
      if (pool != null) pool.close();
    }
  }

  private static void closeQuietly(EntityManager em) {
    if (em == null) return;
    try {
      em.close();
    } catch (RuntimeException ignored) {
      // teardown best effort
    }
  }

  private void recreateSchema() {
    data.sql().execute("DROP TABLE IF EXISTS bench_children");
    data.sql().execute("DROP TABLE IF EXISTS bench_owners");
    data.sql().execute("DROP TABLE IF EXISTS bench_batch");
    data.sql().execute("DROP TABLE IF EXISTS bench_simple");
    data.sql()
        .execute(
            "CREATE TABLE bench_owners ("
                + "id BIGINT PRIMARY KEY, name VARCHAR(100), email VARCHAR(100), "
                + "version BIGINT NOT NULL)");
    data.sql()
        .execute(
            "CREATE TABLE bench_children ("
                + "id BIGINT PRIMARY KEY, label VARCHAR(100), owner_id BIGINT, "
                + "CONSTRAINT fk_bench_child_owner FOREIGN KEY (owner_id) REFERENCES bench_owners(id))");
    data.sql()
        .execute(
            "CREATE TABLE bench_batch ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, value VARCHAR(64))");
    data.sql()
        .execute(
            "CREATE TABLE bench_simple ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, value VARCHAR(64))");
  }

  private void seed() {
    List<Object[]> owners = new ArrayList<>(rows);
    for (int i = 1; i <= rows; i++) {
      owners.add(new Object[] {(long) i, "owner-" + i, "owner-" + i + "@example.com", 0L});
    }
    data.sql()
        .batchUpdate(
            "INSERT INTO bench_owners(id, name, email, version) VALUES (?, ?, ?, ?)", owners, 200);
    List<Object[]> children = new ArrayList<>(rows * CHILDREN_PER_OWNER);
    long childId = 1;
    for (int i = 1; i <= rows; i++) {
      for (int j = 0; j < CHILDREN_PER_OWNER; j++) {
        children.add(new Object[] {childId++, "child-" + i + "-" + j, (long) i});
      }
    }
    data.sql()
        .batchUpdate(
            "INSERT INTO bench_children(id, label, owner_id) VALUES (?, ?, ?)", children, 200);
  }

  @Benchmark
  public Object jdbcQuery() {
    return data.sql()
        .queryOne(
            "SELECT id, name, email FROM bench_owners WHERE id = ?", OWNER_MAPPER, targetId)
        .orElseThrow();
  }

  @Benchmark
  public int jdbcBatchInsert() {
    return data.sql().batchUpdate("INSERT INTO bench_batch(value) VALUES (?)", batchInsertParams)
        .length;
  }

  @Benchmark
  public List<OwnerDto> dtoMapping() {
    return queryEm.createQuery(BenchOwner.class).where("id", targetId).getResultList(OwnerDto.class);
  }

  @Benchmark
  public BenchOwner ormFind() {
    EntityManager em = emf.createEntityManager(data.sql());
    try {
      return em.find(BenchOwner.class, targetId);
    } finally {
      em.close();
    }
  }

  @Benchmark
  public BenchOwner identityMapHit() {
    return identityEm.find(BenchOwner.class, targetId);
  }

  @Benchmark
  public void dirtyChecking() {
    dirtyTarget.name = "dirty-" + (dirtyCounter.incrementAndGet() & 1023);
    dirtyEm.flush();
  }

  @Benchmark
  public void ormFlush() {
    EntityManager em = emf.createEntityManager(data.sql());
    try {
      BenchSimple entity = new BenchSimple();
      entity.value = "flush-value";
      em.persist(entity);
      em.flush();
    } finally {
      em.close();
    }
  }

  @Benchmark
  public long batchRelationFetch() {
    EntityManager em = emf.createEntityManager(data.sql());
    try {
      List<BenchOwner> owners =
          em.createQuery(BenchOwner.class)
              .orderBy("id", true)
              .limit(BATCH_RELATION_OWNERS)
              .getResultList();
      long count = 0;
      for (BenchOwner owner : owners) {
        count += owner.children.size();
      }
      return count;
    } finally {
      em.close();
    }
  }

  @Benchmark
  public long streaming() {
    SqlOperations sql = data.sql();
    try (Stream<OwnerDto> stream = sql.stream(streamSql, OWNER_MAPPER)) {
      return stream.count();
    }
  }

  @Benchmark
  @Threads(4)
  public Object concurrentJdbcQuery() {
    return jdbcQuery();
  }

  @Benchmark
  @Threads(4)
  public BenchOwner concurrentOrmFind() {
    return ormFind();
  }

  public record OwnerDto(Long id, String name, String email) {}

  @Entity
  @Table(name = "bench_owners")
  public static class BenchOwner {
    @Id Long id;
    String name;
    String email;
    @Version Long version;

    @OneToMany(mappedBy = "owner", fetch = FetchType.LAZY)
    List<BenchChild> children;
  }

  @Entity
  @Table(name = "bench_children")
  public static class BenchChild {
    @Id Long id;
    String label;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    BenchOwner owner;
  }

  @Entity
  @Table(name = "bench_simple")
  public static class BenchSimple {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    String value;
  }
}
