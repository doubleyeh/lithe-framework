package io.lithe.data.starter;

import io.lithe.data.DataAccess;
import io.lithe.data.dialect.Dialect;
import io.lithe.data.dialect.mysql.MySqlDialect;
import io.lithe.data.jdbc.JdbcDataAccess;
import io.lithe.data.orm.EntityManagerFactory;
import io.lithe.data.orm.cache.SecondLevelCache;
import io.lithe.data.orm.metadata.EntityMetadataRegistry;
import io.lithe.data.query.QueryBuilder;
import io.lithe.data.repository.Repositories;
import io.lithe.data.repository.Repository;
import java.util.Objects;
import javax.sql.DataSource;

/** Unified LITHE Data assembly entry; never closes the user-supplied DataSource. */
public final class LitheData implements AutoCloseable {

  private final DataAccess dataAccess;
  private final EntityManagerFactory entityManagerFactory;
  private final Dialect dialect;
  private final EntityMetadataRegistry metadataRegistry;

  private LitheData(Builder builder) {
    this.dialect = builder.dialect;
    this.metadataRegistry = builder.metadataRegistry;
    JdbcDataAccess.Builder accessBuilder =
        JdbcDataAccess.builder(builder.dataSource).fetchSize(builder.fetchSize);
    if (builder.typeHandlers != null) accessBuilder.typeHandlers(builder.typeHandlers);
    if (builder.sqlListener != null) accessBuilder.sqlListener(builder.sqlListener);
    for (var entry : builder.registeredHandlers.entrySet()) {
      accessBuilder.registerTypeHandler(
          (Class) entry.getKey(), (io.lithe.data.TypeHandler) entry.getValue());
    }
    this.dataAccess = accessBuilder.build();
    this.entityManagerFactory =
        EntityManagerFactory.builder(dataAccess, dialect)
            .metadataRegistry(metadataRegistry)
            .batchSize(builder.batchSize)
            .secondLevelCache(builder.secondLevelCache)
            .defaultFlushMode(builder.flushMode)
            .build();
  }

  public static LitheData create(DataSource dataSource) {
    return builder(dataSource).build();
  }

  public static Builder builder(DataSource dataSource) {
    return new Builder(dataSource);
  }

  public DataAccess dataAccess() {
    return dataAccess;
  }

  public EntityManagerFactory entityManagerFactory() {
    return entityManagerFactory;
  }

  public Dialect dialect() {
    return dialect;
  }

  public EntityMetadataRegistry metadataRegistry() {
    return metadataRegistry;
  }

  public <T, ID> Repository<T, ID> repository(
      io.lithe.data.orm.EntityManager entityManager, Class<T> type) {
    return Repositories.create(entityManager, type);
  }

  /**
   * Returns a repository bound to the current transaction's EntityManager; requires an active
   * transaction when invoked.
   */
  public <T, ID> Repository<T, ID> repository(Class<T> type) {
    return Repositories.transactional(entityManagerFactory, type);
  }

  /** Returns the EntityManager bound to the current transaction, opening it on first use. */
  public io.lithe.data.orm.EntityManager currentEntityManager() {
    return entityManagerFactory.currentEntityManager();
  }

  public QueryBuilder selectQuery(String... columns) {
    return QueryBuilder.select(dialect, columns);
  }

  @Override
  public void close() {
    dataAccess.close();
  }

  public static final class Builder {
    private final DataSource dataSource;
    private Dialect dialect = MySqlDialect.INSTANCE;
    private EntityMetadataRegistry metadataRegistry = new EntityMetadataRegistry();
    private int fetchSize = 256;
    private int batchSize = 100;
    private io.lithe.data.TypeHandlerRegistry typeHandlers;
    private io.lithe.data.SqlListener sqlListener;
    private SecondLevelCache secondLevelCache;
    private io.lithe.data.orm.FlushMode flushMode = io.lithe.data.orm.FlushMode.COMMIT;
    private final java.util.Map<Class<?>, Object> registeredHandlers =
        new java.util.LinkedHashMap<>();

    private Builder(DataSource dataSource) {
      this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    public Builder dialect(Dialect dialect) {
      this.dialect = Objects.requireNonNull(dialect, "dialect");
      return this;
    }

    public Builder metadataRegistry(EntityMetadataRegistry registry) {
      this.metadataRegistry = Objects.requireNonNull(registry, "registry");
      return this;
    }

    public Builder loadGeneratedMetadata(ClassLoader classLoader) {
      this.metadataRegistry.loadGenerated(classLoader);
      return this;
    }

    public Builder fetchSize(int fetchSize) {
      this.fetchSize = fetchSize;
      return this;
    }

    public Builder batchSize(int batchSize) {
      this.batchSize = batchSize;
      return this;
    }

    public Builder typeHandlers(io.lithe.data.TypeHandlerRegistry handlers) {
      this.typeHandlers = Objects.requireNonNull(handlers, "handlers");
      return this;
    }

    public <T> Builder registerTypeHandler(Class<T> type, io.lithe.data.TypeHandler<T> handler) {
      registeredHandlers.put(type, handler);
      return this;
    }

    public Builder sqlListener(io.lithe.data.SqlListener listener) {
      this.sqlListener = Objects.requireNonNull(listener, "listener");
      return this;
    }

    public Builder secondLevelCache(SecondLevelCache cache) {
      this.secondLevelCache = cache;
      return this;
    }

    public Builder flushMode(io.lithe.data.orm.FlushMode flushMode) {
      this.flushMode = Objects.requireNonNull(flushMode, "flushMode");
      return this;
    }

    public LitheData build() {
      return new LitheData(this);
    }
  }
}
