package io.lithe.data.orm;

import io.lithe.data.DataAccess;
import io.lithe.data.PersistenceException;
import io.lithe.data.TransactionCallback;
import io.lithe.data.TransactionContext;
import io.lithe.data.TransactionSynchronization;
import io.lithe.data.dialect.Dialect;
import io.lithe.data.orm.cache.SecondLevelCache;
import io.lithe.data.orm.metadata.EntityMetadataRegistry;
import java.util.Objects;
import java.util.Optional;

/** Factory assembling ORM EntityManagers over a LITHE DataAccess and Dialect. */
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

  /**
   * Runs work inside a transaction; COMMIT flush mode flushes before transaction commit.
   *
   * <p>The callback receives the same transaction-bound EntityManager returned by {@link
   * #currentEntityManager()}. When called from within a declarative {@code @Transactional} method,
   * both therefore share one PersistenceContext (Identity Map), so entities loaded or persisted
   * through either path are consistent. The EntityManager is closed by the transaction
   * synchronization when the outermost transaction completes, not by this method.
   */
  public <T> T inTransaction(EntityManagerCallback<T> callback) {
    Objects.requireNonNull(callback, "callback");
    return dataAccess
        .transaction()
        .required(
            new TransactionCallback<T>() {
              @Override
              public T execute(io.lithe.data.DataSession session) throws Exception {
                // currentEntityManager() binds the EM to the active transaction and registers
                // beforeCommit flush / afterCompletion close; the transaction owns its lifecycle.
                return callback.execute(currentEntityManager());
              }
            });
  }

  /**
   * Returns the EntityManager bound to the current transaction, opening it on first access.
   *
   * <p>The EntityManager shares the active transaction's SQL session, flushes before commit when
   * its FlushMode is COMMIT, and is closed after transaction completion. Repeated calls within the
   * same transaction return the same instance and PersistenceContext.
   */
  public EntityManager currentEntityManager() {
    Optional<TransactionContext> current = dataAccess.currentTransaction();
    if (current == null || current.isEmpty()) {
      throw new PersistenceException(
          "currentEntityManager requires an active transaction on the current thread");
    }
    TransactionContext transaction = current.get();
    synchronized (transaction) {
      Optional<EntityManager> existing = transaction.getResource(EntityManager.class);
      if (existing != null && existing.isPresent()) {
        return existing.get();
      }
      SimpleEntityManager entityManager =
          new SimpleEntityManager(this, dataAccess.operations(), false);
      transaction.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void beforeCommit(boolean readOnly) {
              if (entityManager.flushMode() == FlushMode.COMMIT) {
                entityManager.flush();
              }
            }

            @Override
            public void afterCompletion(boolean committed) {
              entityManager.close();
            }

            @Override
            public Object beforeSavepoint(String name) {
              return entityManager instanceof SimpleEntityManager simple
                  ? simple.savepoint()
                  : null;
            }

            @Override
            public void afterSavepointRollback(String name, Object token, boolean committed) {
              if (entityManager instanceof SimpleEntityManager simple) {
                simple.rollbackToSavepoint(token);
              }
            }
          });
      transaction.setResource(EntityManager.class, entityManager);
      return entityManager;
    }
  }

  /** Returns the EntityManager already bound to the active transaction, if any. */
  public Optional<EntityManager> currentEntityManagerIfPresent() {
    Optional<TransactionContext> current = dataAccess.currentTransaction();
    if (current == null || current.isEmpty()) {
      return Optional.empty();
    }
    Optional<EntityManager> existing = current.get().getResource(EntityManager.class);
    return existing == null ? Optional.empty() : existing;
  }

  public EntityManager createEntityManager(io.lithe.data.DataSession session) {
    Objects.requireNonNull(session, "session");
    return new SimpleEntityManager(this, session.sql(), false);
  }

  public EntityManager createEntityManager(io.lithe.data.SqlOperations sql) {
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
