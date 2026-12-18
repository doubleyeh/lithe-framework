package io.nova.data.orm;

import io.nova.data.DataAccess;
import io.nova.data.TransactionCallback;
import io.nova.data.dialect.Dialect;
import io.nova.data.orm.cache.SecondLevelCache;
import io.nova.data.orm.metadata.EntityMetadataRegistry;
import java.util.Objects;

/** Factory assembling ORM EntityManagers over a NOVA DataAccess and Dialect. */
public final class EntityManagerFactory {

  private final DataAccess dataAccess;
  private final Dialect dialect;
  private final EntityMetadataRegistry metadataRegistry;
  private final SecondLevelCache secondLevelCache;
  private final int batchSize;
  private final FlushMode defaultFlushMode;

  private EntityManagerFactory(Builder builder) {
    this.dataAccess = builder.dataAccess;
    this.dialect = builder.dialect;
    this.metadataRegistry = builder.metadataRegistry;
    this.secondLevelCache = builder.secondLevelCache;
    this.batchSize = builder.batchSize;
    this.defaultFlushMode = builder.defaultFlushMode;
  }

  public static Builder builder(DataAccess dataAccess, Dialect dialect) {
    return new Builder(dataAccess, dialect);
  }

  public DataAccess dataAccess() {
    return dataAccess;
  }

  public Dialect dialect() {
    return dialect;
  }

  public EntityMetadataRegistry metadataRegistry() {
    return metadataRegistry;
  }

  public SecondLevelCache secondLevelCache() {
    return secondLevelCache;
  }

  public int batchSize() {
    return batchSize;
  }

  public FlushMode defaultFlushMode() {
    return defaultFlushMode;
  }

  /** Runs work inside a transaction; COMMIT flush mode flushes before transaction commit. */
  public <T> T inTransaction(EntityManagerCallback<T> callback) {
    Objects.requireNonNull(callback, "callback");
    return dataAccess
        .transaction()
        .required(
            new TransactionCallback<T>() {
              @Override
              public T execute(io.nova.data.DataSession session) throws Exception {
                SimpleEntityManager entityManager =
                    new SimpleEntityManager(EntityManagerFactory.this, session.sql(), true);
                try {
                  T result = callback.execute(entityManager);
                  if (entityManager.flushMode() == FlushMode.COMMIT) entityManager.flush();
                  return result;
                } finally {
                  entityManager.close();
                }
              }
            });
  }

  public EntityManager createEntityManager(io.nova.data.DataSession session) {
    Objects.requireNonNull(session, "session");
    return new SimpleEntityManager(this, session.sql(), false);
  }

  public EntityManager createEntityManager(io.nova.data.SqlOperations sql) {
    Objects.requireNonNull(sql, "sql");
    return new SimpleEntityManager(this, sql, false);
  }

  public static final class Builder {
    private final DataAccess dataAccess;
    private final Dialect dialect;
    private EntityMetadataRegistry metadataRegistry = new EntityMetadataRegistry();
    private SecondLevelCache secondLevelCache;
    private int batchSize = 100;
    private FlushMode defaultFlushMode = FlushMode.COMMIT;

    private Builder(DataAccess dataAccess, Dialect dialect) {
      this.dataAccess = Objects.requireNonNull(dataAccess, "dataAccess");
      this.dialect = Objects.requireNonNull(dialect, "dialect");
    }

    public Builder metadataRegistry(EntityMetadataRegistry metadataRegistry) {
      this.metadataRegistry = Objects.requireNonNull(metadataRegistry, "metadataRegistry");
      return this;
    }

    public Builder loadGeneratedMetadata(ClassLoader classLoader) {
      this.metadataRegistry.loadGenerated(classLoader);
      return this;
    }

    public Builder secondLevelCache(SecondLevelCache secondLevelCache) {
      this.secondLevelCache = secondLevelCache;
      return this;
    }

    public Builder batchSize(int batchSize) {
      if (batchSize <= 0) throw new IllegalArgumentException("batchSize must be greater than zero");
      this.batchSize = batchSize;
      return this;
    }

    public Builder defaultFlushMode(FlushMode defaultFlushMode) {
      this.defaultFlushMode = Objects.requireNonNull(defaultFlushMode, "defaultFlushMode");
      return this;
    }

    public EntityManagerFactory build() {
      return new EntityManagerFactory(this);
    }
  }
}
