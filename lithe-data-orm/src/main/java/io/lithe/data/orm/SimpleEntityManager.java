package io.lithe.data.orm;

import io.lithe.data.GeneratedKeys;
import io.lithe.data.LazyInitializationException;
import io.lithe.data.MappingException;
import io.lithe.data.OptimisticLockException;
import io.lithe.data.PersistenceException;
import io.lithe.data.ResultRow;
import io.lithe.data.SqlOperations;
import io.lithe.data.orm.annotation.CascadeType;
import io.lithe.data.orm.annotation.FetchType;
import io.lithe.data.orm.annotation.GenerationType;
import io.lithe.data.orm.cache.SecondLevelCache;
import io.lithe.data.orm.metadata.EntityMetadata;
import io.lithe.data.orm.metadata.EntityMetadata.ColumnInfo;
import io.lithe.data.orm.metadata.EntityMetadata.EmbeddedInfo;
import io.lithe.data.orm.metadata.EntityMetadata.RelationInfo;
import io.lithe.data.orm.metadata.EntityMetadata.RelationKind;
import io.lithe.data.orm.metadata.EntityMetadataRegistry;
import io.lithe.data.orm.metadata.LifecycleEvent;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

final class SimpleEntityManager implements EntityManager {

  private final EntityManagerFactory factory;
  private final SqlOperations sql;
  private final PersistenceContext context = new PersistenceContext();
  private final boolean closeOnFinish;
  private FlushMode flushMode;
  private boolean closed;
  private final Set<Object> removing = Collections.newSetFromMap(new IdentityHashMap<>());
  private final Set<Object> merging = Collections.newSetFromMap(new IdentityHashMap<>());
  private final Map<Object, Object> mergeResults = new IdentityHashMap<>();
  private int mergeDepth;
  private final Set<Object> refreshing = Collections.newSetFromMap(new IdentityHashMap<>());
  private final Set<Object> detaching = Collections.newSetFromMap(new IdentityHashMap<>());
  private final java.util.concurrent.atomic.AtomicLong identityMapHits =
      new java.util.concurrent.atomic.AtomicLong();
  private final java.util.concurrent.atomic.AtomicLong finds =
      new java.util.concurrent.atomic.AtomicLong();
  private final java.util.concurrent.atomic.AtomicLong queries =
      new java.util.concurrent.atomic.AtomicLong();
  private final java.util.concurrent.atomic.AtomicLong inserts =
      new java.util.concurrent.atomic.AtomicLong();
  private final java.util.concurrent.atomic.AtomicLong updates =
      new java.util.concurrent.atomic.AtomicLong();
  private final java.util.concurrent.atomic.AtomicLong deletes =
      new java.util.concurrent.atomic.AtomicLong();
  private final java.util.concurrent.atomic.AtomicLong batchStatements =
      new java.util.concurrent.atomic.AtomicLong();
  private final java.util.concurrent.atomic.AtomicLong relationBatchLoads =
      new java.util.concurrent.atomic.AtomicLong();
  private final java.util.concurrent.atomic.AtomicLong joinFetches =
      new java.util.concurrent.atomic.AtomicLong();

  SimpleEntityManager(EntityManagerFactory factory, SqlOperations sql, boolean transactional) {
    this.factory = factory;
    this.sql = sql;
    this.closeOnFinish = transactional;
    this.flushMode = factory.defaultFlushMode();
  }

  private EntityMetadata meta(Class<?> type) {
    EntityMetadataRegistry registry = factory.metadataRegistry();
    Class<?> candidate = type;
    while (candidate != null && candidate != Object.class) {
      if (registry.isEntity(candidate)) return registry.metadata(candidate);
      candidate = candidate.getSuperclass();
    }
    throw new PersistenceException("unknown entity type: " + type.getName());
  }

  private EntityMetadata metaFor(Object entity) {
    PersistenceContext.Entry entry = context.entryOf(entity);
    if (entry != null) return entry.metadata;
    return meta(entity.getClass());
  }

  private void requireOpen() {
    if (closed) throw new PersistenceException("EntityManager is closed");
    if (!context.isActive()) throw new PersistenceException("PersistenceContext is closed");
  }

  @Override
  public void persist(Object entity) {
    requireOpen();
    Objects.requireNonNull(entity, "entity");
    EntityMetadata metadata = metaFor(entity);
    PersistenceContext.Entry existing = context.entryOf(entity);
    if (existing != null) {
      if (existing.state == EntityState.REMOVED)
        throw new PersistenceException("entity is marked removed");
      return;
    }
    if (context.isDetached(entity))
      throw new PersistenceException(
          "detached entity passed to persist: " + entity.getClass().getName());
    Object id = readId(metadata, entity);
    if (id != null && metadata.id().generation() == GenerationType.ASSIGNED) {
      if (context.entryByKey(metadata.entityType(), normalizeId(metadata, id)) != null) {
        throw new PersistenceException("entity with same id already managed: " + id);
      }
    }
    invokeCallbacks(metadata, entity, LifecycleEvent.PRE_PERSIST);
    PersistenceContext.Entry entry =
        context.registerNew(entity, metadata, id == null ? null : normalizeId(metadata, id));
    cascade(entity, metadata, CascadeType.PERSIST);
  }

  @Override
  public <T> T find(Class<T> type, Object id) {
    return find(type, id, null);
  }

  @Override
  public <T> T find(Class<T> type, Object id, LockModeType lockMode) {
    requireOpen();
    EntityMetadata metadata = meta(type);
    Objects.requireNonNull(id, "id");
    Object normalizedId = normalizeId(metadata, id);
    finds.incrementAndGet();
    T loaded = context.findByIdentity(type, normalizedId);
    if (loaded != null) {
      identityMapHits.incrementAndGet();
      PersistenceContext.Entry loadedEntry = context.entryByKey(type, normalizedId);
      if (loadedEntry != null
          && loadedEntry.lazyToOne != null
          && !loadedEntry.lazyToOne.initialized) {
        loadedEntry.lazyToOne.ensureInitialized();
      }
      if (lockMode != null) lock(loaded, lockMode);
      return loaded;
    }
    if (context.entryByKey(type, normalizedId) != null) return null;
    SecondLevelCache cache = factory.secondLevelCache();
    if (lockMode == null && cache != null && metadata.relations().isEmpty()) {
      Optional<Object> cached = cache.get(type, normalizedId);
      if (cached.isPresent()) {
        Object entity = copyBasicToNew(metadata, cached.get());
        PersistenceContext.Entry entry = context.registerManaged(entity, metadata, normalizedId);
        snapshot(entry);
        invokeCallbacks(metadata, entity, LifecycleEvent.POST_LOAD);
        return type.cast(entity);
      }
    }
    recordQuery();
    String select = selectSql(metadata, lockMode);
    Map<String, Object> fkValues = new LinkedHashMap<>();
    Optional<Object> row =
        sql.queryOne(
            select, rowValue -> materializeBasic(metadata, rowValue, fkValues), normalizedId);
    if (row.isEmpty()) return null;
    Object entity = row.get();
    PersistenceContext.Entry existing = context.entryByKey(type, normalizedId);
    if (existing != null && existing.state != EntityState.REMOVED)
      return type.cast(existing.entity);
    PersistenceContext.Entry entry = context.registerManaged(entity, metadata, normalizedId);
    applyToOneRelations(metadata, entity, fkValues, entry);
    createCollectionProxies(entry, metadata);
    initializeEagerCollections(metadata, List.of(entry));
    snapshot(entry);
    invokeCallbacks(metadata, entity, LifecycleEvent.POST_LOAD);
    if (lockMode == null && cache != null && metadata.relations().isEmpty()) {
      cache.put(type, normalizedId, copyBasicToNew(metadata, entity));
    }
    return type.cast(entity);
  }

  @Override
  public <T> T getReference(Class<T> type, Object id) {
    requireOpen();
    EntityMetadata metadata = meta(type);
    Objects.requireNonNull(id, "id");
    Object normalizedId = normalizeId(metadata, id);
    PersistenceContext.Entry existing = context.entryByKey(metadata.entityType(), normalizedId);
    if (existing != null) {
      identityMapHits.incrementAndGet();
      if (existing.state == EntityState.REMOVED) {
        throw new PersistenceException(
            "reference target is removed: " + type.getSimpleName() + "[" + id + "]");
      }
      return type.cast(existing.entity);
    }
    return type.cast(createOwningLazyProxy(metadata, normalizedId));
  }

  @Override
  public <T> T merge(T entity) {
    requireOpen();
    Objects.requireNonNull(entity, "entity");
    boolean root = mergeDepth++ == 0;
    try {
      if (mergeResults.containsKey(entity)) return cast(mergeResults.get(entity));
      PersistenceContext.Entry managedEntry = context.entryOf(entity);
      if (managedEntry != null && managedEntry.state != EntityState.REMOVED) {
        if (managedEntry.lazyToOne != null && !managedEntry.lazyToOne.initialized) {
          managedEntry.lazyToOne.ensureInitialized();
        }
        mergeResults.put(entity, entity);
        return entity;
      }
      if (!merging.add(entity)) return cast(mergeResults.getOrDefault(entity, entity));
      try {
        EntityMetadata metadata = metaFor(entity);
        Object id = readId(metadata, entity);
        Object result;
        if (id == null) {
          Object copy = metadata.newInstance();
          copyBasicFields(metadata, entity, copy);
          context.registerNew(copy, metadata, null);
          mergeResults.put(entity, copy);
          cascadeMergeRelations(metadata, entity, copy);
          result = copy;
        } else {
          Object normalizedId = normalizeId(metadata, id);
          Object existing = find((Class<T>) metadata.entityType(), normalizedId);
          if (existing == null) {
            Object copy = metadata.newInstance();
            copyBasicFields(metadata, entity, copy);
            writeId(metadata, copy, normalizedId);
            context.registerNew(copy, metadata, normalizedId);
            mergeResults.put(entity, copy);
            cascadeMergeRelations(metadata, entity, copy);
            result = copy;
          } else {
            mergeResults.put(entity, existing);
            if (existing != entity) {
              copyBasicFields(metadata, entity, existing);
              cascadeMergeRelations(metadata, entity, existing);
            }
            result = existing;
          }
        }
        mergeResults.put(entity, result);
        return cast(result);
      } finally {
        merging.remove(entity);
      }
    } finally {
      if (--mergeDepth == 0) {
        merging.clear();
        mergeResults.clear();
      }
    }
  }

  private void cascadeMergeRelations(EntityMetadata metadata, Object source, Object target) {
    for (RelationInfo relation : metadata.relations()) {
      if (!relation.cascades(CascadeType.MERGE)) continue;
      Object sourceValue = metadata.readField(source, metadata.field(relation.fieldName()));
      if (sourceValue == null) {
        if (isOwningToOne(relation)) {
          metadata.writeField(target, metadata.field(relation.fieldName()), null);
        }
        continue;
      }
      if (sourceValue instanceof Collection<?> sourceCollection) {
        Collection<Object> targetCollection = targetCollection(metadata, target, relation);
        List<Object> previous = new ArrayList<>(targetCollection);
        List<Object> mergedChildren = new ArrayList<>();
        for (Object child : new ArrayList<>(sourceCollection)) {
          if (child == null) continue;
          Object mergedChild = merge(child);
          if (mergedChild != null && !mergedChildren.contains(mergedChild)) {
            mergedChildren.add(mergedChild);
            if (relation.kind() == RelationKind.ONE_TO_MANY && !relation.mappedBy().isEmpty()) {
              EntityMetadata childMeta = meta(relation.targetType());
              if (childMeta.field(relation.mappedBy()) != null) {
                childMeta.writeField(mergedChild, childMeta.field(relation.mappedBy()), target);
              }
            }
          }
        }
        targetCollection.clear();
        for (Object mergedChild : mergedChildren) {
          if (!targetCollection.contains(mergedChild)) targetCollection.add(mergedChild);
        }
        if (relation.kind() == RelationKind.ONE_TO_MANY && !relation.mappedBy().isEmpty()) {
          EntityMetadata childMeta = meta(relation.targetType());
          if (childMeta.field(relation.mappedBy()) != null) {
            for (Object oldChild : previous) {
              if (oldChild == null || mergedChildren.contains(oldChild)) continue;
              if (childMeta.readField(oldChild, childMeta.field(relation.mappedBy())) == target) {
                childMeta.writeField(oldChild, childMeta.field(relation.mappedBy()), null);
              }
            }
          }
        }
      } else {
        Object mergedChild = merge(sourceValue);
        metadata.writeField(target, metadata.field(relation.fieldName()), mergedChild);
      }
    }
  }

  private Collection<Object> targetCollection(
      EntityMetadata metadata, Object target, RelationInfo relation) {
    PersistenceContext.Entry targetEntry = context.entryOf(target);
    PersistenceContext.LazyCollection lazy =
        targetEntry == null ? null : targetEntry.lazyCollections.get(relation.fieldName());
    if (targetEntry != null && lazy != null && !lazy.initialized) {
      ensureLazyInitialized(targetEntry, metadata, relation, lazy);
    }
    if (lazy != null) return lazy.delegate;
    Object current = metadata.readField(target, metadata.field(relation.fieldName()));
    if (current instanceof Collection<?> collection && !Proxy.isProxyClass(collection.getClass())) {
      @SuppressWarnings("unchecked")
      Collection<Object> existing = (Collection<Object>) collection;
      return existing;
    }
    Field field = metadata.field(relation.fieldName());
    Collection<Object> created =
        Set.class.isAssignableFrom(field.getType()) ? new LinkedHashSet<>() : new ArrayList<>();
    metadata.writeField(target, field, created);
    return created;
  }

  @Override
  public void remove(Object entity) {
    requireOpen();
    Objects.requireNonNull(entity, "entity");
    if (!removing.add(entity)) return;
    try {
      PersistenceContext.Entry entry = context.entryOf(entity);
      if (entry == null) throw new PersistenceException("entity is not managed");
      if (entry.state == EntityState.REMOVED) return;
      EntityMetadata metadata = entry.metadata;
      invokeCallbacks(metadata, entity, LifecycleEvent.PRE_REMOVE);
      cascadeRemove(entity, metadata, entry);
      if (entry.isNew) {
        context.removeEntry(entry);
        return;
      }
      entry.state = EntityState.REMOVED;
      context.removeIdentity(entry);
    } finally {
      removing.remove(entity);
    }
  }

  private void cascadeRemove(
      Object entity, EntityMetadata metadata, PersistenceContext.Entry entry) {
    for (RelationInfo relation : metadata.relations()) {
      if (!relation.cascades(CascadeType.REMOVE)) continue;
      Object value = metadata.readField(entity, metadata.field(relation.fieldName()));
      if (value == null) continue;
      if (value instanceof Collection<?> collection) {
        PersistenceContext.LazyCollection lazy = entry.lazyCollections.get(relation.fieldName());
        if (lazy != null) ensureLazyInitialized(entry, metadata, relation, lazy);
        Object current = metadata.readField(entity, metadata.field(relation.fieldName()));
        Collection<?> source = current instanceof Collection<?> c ? c : collection;
        for (Object child : new ArrayList<>(source)) if (child != null) removeQuietly(child);
      } else if (value instanceof Map<?, ?> map) {
        for (Object child : new ArrayList<>(map.values())) if (child != null) removeQuietly(child);
      } else {
        removeQuietly(value);
      }
    }
  }

  private void removeQuietly(Object child) {
    PersistenceContext.Entry childEntry = context.entryOf(child);
    if (childEntry != null && childEntry.state != EntityState.REMOVED) remove(child);
  }

  private void cascade(Object entity, EntityMetadata metadata, CascadeType cascadeType) {
    for (RelationInfo relation : metadata.relations()) {
      if (!relation.cascades(cascadeType)) continue;
      Object value = metadata.readField(entity, metadata.field(relation.fieldName()));
      if (value == null) continue;
      if (value instanceof Collection<?> collection) {
        for (Object child : new ArrayList<>(collection))
          if (child != null) cascadeSingle(child, cascadeType);
      } else if (value instanceof Map<?, ?> map) {
        for (Object child : new ArrayList<>(map.values()))
          if (child != null) cascadeSingle(child, cascadeType);
      } else {
        cascadeSingle(value, cascadeType);
      }
    }
  }

  private void cascadeSingle(Object child, CascadeType cascadeType) {
    if (context.entryOf(child) != null) return;
    if (cascadeType == CascadeType.PERSIST) {
      persist(child);
    } else if (cascadeType == CascadeType.REMOVE) {
      if (context.entryOf(child) != null) remove(child);
    } else if (cascadeType == CascadeType.MERGE) {
      merge(child);
    }
  }

  @Override
  public void refresh(Object entity) {
    requireOpen();
    PersistenceContext.Entry entry = context.entryOf(entity);
    if (entry == null) throw new PersistenceException("entity is not managed");
    if (!refreshing.add(entity)) return;
    try {
      if (entry.lazyToOne != null && !entry.lazyToOne.initialized)
        entry.lazyToOne.ensureInitialized();
      EntityMetadata metadata = entry.metadata;
      Object id = entry.id != null ? entry.id : readId(metadata, entity);
      String select = selectSql(metadata, null);
      Map<String, Object> fkValues = new LinkedHashMap<>();
      Optional<Object> row =
          sql.queryOne(select, rowValue -> materializeBasic(metadata, rowValue, fkValues), id);
      if (row.isEmpty()) {
        throw new PersistenceException(
            "entity no longer exists: " + metadata.entityType().getSimpleName() + "[" + id + "]");
      }
      Object fresh = row.get();
      Map<String, List<Object>> initializedCollections = new LinkedHashMap<>();
      for (RelationInfo relation : metadata.relations()) {
        if (relation.kind() != RelationKind.ONE_TO_MANY
            && relation.kind() != RelationKind.MANY_TO_MANY) continue;
        PersistenceContext.LazyCollection lazy = entry.lazyCollections.get(relation.fieldName());
        if (lazy != null && lazy.initialized) {
          initializedCollections.put(relation.fieldName(), new ArrayList<>(lazy.delegate));
        }
      }
      copyBasicFields(metadata, fresh, entity);
      entry.lazyCollections.clear();
      createCollectionProxies(entry, metadata);
      initializeEagerCollections(metadata, List.of(entry));
      applyToOneRelations(metadata, entity, fkValues, entry);
      cascadeRefreshRelations(metadata, entity, entry, initializedCollections);
    } finally {
      refreshing.remove(entity);
    }
  }

  private void cascadeRefreshRelations(
      EntityMetadata metadata,
      Object entity,
      PersistenceContext.Entry entry,
      Map<String, List<Object>> initializedCollections) {
    for (RelationInfo relation : metadata.relations()) {
      if (!relation.cascades(CascadeType.REFRESH)) continue;
      Object value = metadata.readField(entity, metadata.field(relation.fieldName()));
      if (value == null) continue;
      if (value instanceof Collection<?> collection) {
        PersistenceContext.LazyCollection lazy = entry.lazyCollections.get(relation.fieldName());
        Collection<?> source;
        List<Object> previouslyInitialized = initializedCollections.get(relation.fieldName());
        if (previouslyInitialized != null) {
          source = previouslyInitialized;
        } else {
          if (lazy != null && !lazy.initialized) continue;
          source =
              lazy != null
                  ? lazy.delegate
                  : (Proxy.isProxyClass(collection.getClass()) ? null : collection);
        }
        if (source == null) continue;
        for (Object child : new ArrayList<>(source)) {
          if (child != null && context.entryOf(child) != null) refresh(child);
        }
      } else if (context.entryOf(value) != null) {
        refresh(value);
      }
    }
  }

  @Override
  public void detach(Object entity) {
    requireOpen();
    if (entity == null) return;
    PersistenceContext.Entry entry = context.entryOf(entity);
    if (entry == null) return;
    detachRecursive(entity, entry);
  }

  private void detachRecursive(Object entity, PersistenceContext.Entry entry) {
    if (!detaching.add(entity)) return;
    try {
      EntityMetadata metadata = entry.metadata;
      for (RelationInfo relation : metadata.relations()) {
        if (!relation.cascades(CascadeType.DETACH)) continue;
        Object value = metadata.readField(entity, metadata.field(relation.fieldName()));
        if (value == null) continue;
        if (value instanceof Collection<?> collection) {
          PersistenceContext.LazyCollection lazy = entry.lazyCollections.get(relation.fieldName());
          if (lazy != null && !lazy.initialized) continue;
          Collection<?> source =
              lazy != null
                  ? lazy.delegate
                  : (Proxy.isProxyClass(collection.getClass()) ? null : collection);
          if (source == null) continue;
          for (Object child : new ArrayList<>(source)) {
            if (child != null) detachIfManaged(child);
          }
        } else {
          detachIfManaged(value);
        }
      }
      context.detach(entry);
    } finally {
      detaching.remove(entity);
    }
  }

  private void detachIfManaged(Object child) {
    PersistenceContext.Entry childEntry = context.entryOf(child);
    if (childEntry != null) detachRecursive(child, childEntry);
  }

  @Override
  public void clear() {
    requireOpen();
    if (hasUnflushedChanges()) {
      throw new PersistenceException("cannot clear PersistenceContext with unflushed changes");
    }
    context.clearEntries();
  }

  private boolean hasUnflushedChanges() {
    for (PersistenceContext.Entry entry : context.managedEntries()) {
      if (entry.lazyToOne != null && !entry.lazyToOne.initialized) continue;
      if (entry.state == EntityState.REMOVED || entry.isNew) return true;
      if (!dirtyColumns(entry).isEmpty()) return true;
      if (!dirtyToOnes(entry).isEmpty()) return true;
    }
    return false;
  }

  @Override
  public boolean contains(Object entity) {
    PersistenceContext.Entry entry = context.entryOf(entity);
    return entry != null && entry.state != EntityState.REMOVED;
  }

  @Override
  public EntityState state(Object entity) {
    PersistenceContext.Entry entry = context.entryOf(entity);
    if (entry != null)
      return entry.state == EntityState.REMOVED ? EntityState.REMOVED : EntityState.MANAGED;
    if (context.isDetached(entity)) return EntityState.DETACHED;
    if (entity == null) return EntityState.DETACHED;
    try {
      EntityMetadata metadata = meta(entity.getClass());
      Object id = readId(metadata, entity);
      return id == null ? EntityState.NEW : EntityState.DETACHED;
    } catch (RuntimeException ex) {
      return EntityState.DETACHED;
    }
  }

  @Override
  public void lock(Object entity, LockModeType lockMode) {
    requireOpen();
    Objects.requireNonNull(lockMode, "lockMode");
    PersistenceContext.Entry entry = context.entryOf(entity);
    if (entry == null) throw new PersistenceException("entity is not managed");
    String clause =
        lockMode == LockModeType.PESSIMISTIC_WRITE
            ? factory.dialect().forUpdateClause()
            : factory.dialect().forShareClause();
    String table = factory.dialect().quoteIdentifier(entry.metadata.tableName());
    String idColumn = factory.dialect().quoteIdentifier(entry.metadata.id().columnName());
    String lockSql =
        "SELECT " + idColumn + " FROM " + table + " WHERE " + idColumn + " = ? " + clause;
    if (sql.queryOne(lockSql, r -> r.getObject(1), entry.id).isEmpty()) {
      throw new PersistenceException("entity row not found for lock");
    }
  }

  @Override
  public FlushMode flushMode() {
    return flushMode;
  }

  @Override
  public void setFlushMode(FlushMode flushMode) {
    this.flushMode = Objects.requireNonNull(flushMode, "flushMode");
  }

  @Override
  public SqlOperations sql() {
    return sql;
  }

  @Override
  public EntityMetadata metadata(Class<?> type) {
    return meta(type);
  }

  @Override
  public <T> OrmQuery<T> createQuery(Class<T> type) {
    requireOpen();
    meta(type);
    return new SimpleOrmQuery<>(this, type);
  }

  @Override
  public OrmStatistics statistics() {
    return new OrmStatistics(
        identityMapHits.get(),
        finds.get(),
        queries.get(),
        inserts.get(),
        updates.get(),
        deletes.get(),
        batchStatements.get(),
        relationBatchLoads.get(),
        joinFetches.get());
  }

  void recordQuery() {
    queries.incrementAndGet();
  }

  void recordJoinFetch() {
    joinFetches.incrementAndGet();
  }

  private void invokeCallbacks(EntityMetadata metadata, Object entity, LifecycleEvent event) {
    for (Method callback : metadata.callbacks(event)) {
      try {
        callback.invoke(entity);
      } catch (InvocationTargetException ex) {
        Throwable cause = ex.getTargetException();
        if (cause instanceof RuntimeException runtime) throw runtime;
        if (cause instanceof Error error) throw error;
        throw new PersistenceException("lifecycle callback failed: " + callback.getName(), cause);
      } catch (IllegalAccessException ex) {
        throw new PersistenceException(
            "cannot invoke lifecycle callback " + callback.getName(), ex);
      }
    }
  }

  @Override
  public void close() {
    if (closed) return;
    closed = true;
    context.close();
  }

  /** Captures a savepoint token of this entity manager's persistence context. */
  Object savepoint() {
    return context.savepoint();
  }

  /** Restores this entity manager's persistence context to the captured savepoint token. */
  void rollbackToSavepoint(Object token) {
    if (token instanceof PersistenceContext.SavepointToken savepoint) {
      context.rollbackTo(savepoint);
    }
  }

  // ------------------------------------------------------------------ loading

  private String selectSql(EntityMetadata metadata, LockModeType lockMode) {
    StringBuilder sqlText = new StringBuilder("SELECT ").append(selectColumns(metadata, null));
    sqlText.append(" FROM ").append(factory.dialect().quoteIdentifier(metadata.tableName()));
    sqlText
        .append(" WHERE ")
        .append(factory.dialect().quoteIdentifier(metadata.id().columnName()))
        .append(" = ?");
    if (lockMode != null) {
      sqlText
          .append(' ')
          .append(
              lockMode == LockModeType.PESSIMISTIC_WRITE
                  ? factory.dialect().forUpdateClause()
                  : factory.dialect().forShareClause());
    }
    return sqlText.toString();
  }

  private String selectColumns(EntityMetadata metadata, String alias) {
    List<String> columns = new ArrayList<>();
    columns.add(qualified(metadata.id().columnName(), alias));
    if (metadata.version() != null) columns.add(qualified(metadata.version().columnName(), alias));
    for (ColumnInfo column : metadata.columns()) columns.add(qualified(column.columnName(), alias));
    for (EmbeddedInfo embedded : metadata.embeddeds()) {
      for (ColumnInfo column : embedded.columns())
        columns.add(qualified(column.columnName(), alias));
    }
    for (RelationInfo relation : metadata.relations()) {
      if (isOwningToOne(relation)) {
        columns.add(qualified(relation.joinColumn(), alias));
      }
    }
    return String.join(", ", columns);
  }

  private String qualified(String column, String alias) {
    String quoted = factory.dialect().quoteIdentifier(column);
    return alias == null ? quoted : alias + "." + quoted;
  }

  private Object materializeBasic(
      EntityMetadata metadata, ResultRow row, Map<String, Object> fkValues) {
    Object entity = metadata.newInstance();
    populateBasic(metadata, entity, row, fkValues);
    return entity;
  }

  private void populateBasic(
      EntityMetadata metadata, Object entity, ResultRow row, Map<String, Object> fkValues) {
    writeField(metadata, entity, metadata.id().columnName(), metadata.id().javaType(), row);
    if (metadata.version() != null) {
      writeField(
          metadata, entity, metadata.version().columnName(), metadata.version().javaType(), row);
    }
    for (ColumnInfo column : metadata.columns()) {
      writeField(metadata, entity, column.columnName(), column.javaType(), row);
    }
    for (EmbeddedInfo embedded : metadata.embeddeds()) {
      Field embeddedField = metadata.field(embedded.fieldName());
      Object embeddedObject = newInstance(embedded.embeddableType());
      for (ColumnInfo column : embedded.columns()) {
        Field nested = findField(embedded.embeddableType(), column.fieldName());
        Object value = readColumn(row, column.columnName(), column.javaType());
        try {
          nested.set(embeddedObject, value);
        } catch (IllegalAccessException ex) {
          throw new MappingException("cannot set embedded field " + nested.getName(), ex);
        }
      }
      metadata.writeField(entity, embeddedField, embeddedObject);
    }
    for (RelationInfo relation : metadata.relations()) {
      if (isOwningToOne(relation)) {
        EntityMetadata targetMetadata = meta(relation.targetType());
        Class<?> targetIdType = targetMetadata.id().javaType();
        Object fk = readColumn(row, relation.joinColumn(), targetIdType);
        fkValues.put(relation.fieldName(), fk);
      }
    }
  }

  private void writeField(
      EntityMetadata metadata, Object entity, String columnName, Class<?> type, ResultRow row) {
    String fieldName = fieldNameForColumn(metadata, columnName);
    if (fieldName == null)
      throw new MappingException("metadata has no field for column " + columnName);
    Object value = readColumn(row, columnName, type);
    metadata.writeField(entity, metadata.field(fieldName), value);
  }

  private static String fieldNameForColumn(EntityMetadata metadata, String columnName) {
    if (metadata.id().columnName().equals(columnName)) return metadata.id().fieldName();
    if (metadata.version() != null && metadata.version().columnName().equals(columnName))
      return metadata.version().fieldName();
    for (ColumnInfo column : metadata.columns())
      if (column.columnName().equals(columnName)) return column.fieldName();
    return null;
  }

  private Object readFieldValue(EntityMetadata metadata, Object entity, String fieldName) {
    return metadata.readField(entity, metadata.field(fieldName));
  }

  private Object getFieldValue(EntityMetadata metadata, Object entity, ColumnInfo column) {
    return metadata.readField(entity, metadata.field(column.fieldName()));
  }

  private Object readColumn(ResultRow row, String column, Class<?> type) {
    if (row.isNull(column)) {
      if (type.isPrimitive())
        throw new MappingException("NULL column '" + column + "' for primitive type");
      return null;
    }
    return row.get(column, type);
  }

  private static Field findField(Class<?> type, String name) {
    Class<?> current = type;
    while (current != null && current != Object.class) {
      try {
        Field field = current.getDeclaredField(name);
        field.setAccessible(true);
        return field;
      } catch (NoSuchFieldException ignored) {
        current = current.getSuperclass();
      }
    }
    throw new MappingException("unknown field " + name + " on " + type.getName());
  }

  private static Object newInstance(Class<?> type) {
    try {
      var ctor = type.getDeclaredConstructor();
      ctor.setAccessible(true);
      return ctor.newInstance();
    } catch (ReflectiveOperationException ex) {
      throw new MappingException("cannot instantiate " + type.getName(), ex);
    }
  }

  private static boolean isOwningToOne(RelationInfo relation) {
    return relation.kind() == RelationKind.MANY_TO_ONE
        || (relation.kind() == RelationKind.ONE_TO_ONE && relation.mappedBy().isEmpty());
  }

  // ------------------------------------------------------------------ relations

  private void applyToOneRelations(
      EntityMetadata metadata,
      Object entity,
      Map<String, Object> fkValues,
      PersistenceContext.Entry entry) {
    for (RelationInfo relation : metadata.relations()) {
      if (isOwningToOne(relation)) {
        Object fk = fkValues.get(relation.fieldName());
        Object target = null;
        if (fk != null) {
          EntityMetadata targetMetadata = meta(relation.targetType());
          Object normalized = normalizeId(targetMetadata, fk);
          PersistenceContext.Entry existingTarget =
              context.entryByKey(relation.targetType(), normalized);
          if (existingTarget != null && existingTarget.state != EntityState.REMOVED) {
            if (existingTarget.lazyToOne != null
                && !existingTarget.lazyToOne.initialized
                && relation.fetch() == FetchType.EAGER) {
              existingTarget.lazyToOne.ensureInitialized();
            }
            target = existingTarget.entity;
          } else if (relation.fetch() == FetchType.LAZY) {
            target = createOwningLazyProxy(targetMetadata, normalized);
          } else {
            target = find(relation.targetType(), normalized);
            if (target == null
                && relation.kind() == RelationKind.MANY_TO_ONE
                && !relation.optional()) {
              throw new PersistenceException(
                  "required many-to-one target not found: "
                      + relation.targetType().getSimpleName()
                      + "["
                      + fk
                      + "]");
            }
          }
        }
        metadata.writeField(entity, metadata.field(relation.fieldName()), target);
      } else if (relation.kind() == RelationKind.ONE_TO_ONE && !relation.mappedBy().isEmpty()) {
        EntityMetadata targetMetadata = meta(relation.targetType());
        RelationInfo owning = targetMetadata.relation(relation.mappedBy());
        if (owning == null || !isOwningToOne(owning)) {
          throw new PersistenceException("invalid mappedBy for OneToOne: " + relation.mappedBy());
        }
        PersistenceContext.Entry existingInverse =
            findExistingInverseTarget(targetMetadata, owning, entity, entry);
        if (existingInverse != null) {
          if (relation.fetch() == FetchType.EAGER
              && existingInverse.lazyToOne != null
              && !existingInverse.lazyToOne.initialized) {
            existingInverse.lazyToOne.ensureInitialized();
          }
          metadata.writeField(entity, metadata.field(relation.fieldName()), existingInverse.entity);
        } else if (relation.fetch() == FetchType.LAZY) {
          Object proxy = LazyProxyFactory.create(targetMetadata.entityType(), null);
          PersistenceContext.Entry proxyEntry =
              context.registerLazyProxy(proxy, targetMetadata, null, null);
          LazyToOneState state = new LazyToOneState(this, proxyEntry, true, rawId(entry), owning);
          proxyEntry.lazyToOne = state;
          LazyProxyFactory.attach(proxy, state);
          metadata.writeField(entity, metadata.field(relation.fieldName()), proxy);
        } else {
          String targetTable = factory.dialect().quoteIdentifier(targetMetadata.tableName());
          String idCol = factory.dialect().quoteIdentifier(targetMetadata.id().columnName());
          String fkCol = factory.dialect().quoteIdentifier(owning.joinColumn());
          String query = "SELECT " + idCol + " FROM " + targetTable + " WHERE " + fkCol + " = ?";
          Optional<Object> targetId = sql.queryOne(query, r -> r.getObject(1), rawId(entry));
          Object target =
              targetId
                  .map(id -> find(relation.targetType(), normalizeId(targetMetadata, id)))
                  .orElse(null);
          metadata.writeField(entity, metadata.field(relation.fieldName()), target);
        }
      }
    }
  }

  private Object rawId(PersistenceContext.Entry entry) {
    return entry.id != null
        ? entry.id
        : entry.metadata.readField(
            entry.entity, entry.metadata.field(entry.metadata.id().fieldName()));
  }

  private PersistenceContext.Entry findExistingInverseTarget(
      EntityMetadata targetMetadata,
      RelationInfo owning,
      Object ownerEntity,
      PersistenceContext.Entry ownerEntry) {
    Object ownerId = rawId(ownerEntry);
    for (PersistenceContext.Entry candidate : context.managedEntries()) {
      if (candidate.metadata.entityType() != targetMetadata.entityType()
          || candidate.state == EntityState.REMOVED) continue;
      LazyToOneState state = candidate.lazyToOne;
      if (state != null
          && state.inverse
          && state.inverseRelation == owning
          && ownerIdsEqual(state.inverseOwnerId, ownerId)) {
        return candidate;
      }
      Object reference =
          candidate.metadata.readField(
              candidate.entity, candidate.metadata.field(owning.fieldName()));
      if (reference == ownerEntity) return candidate;
      if (reference != null && ownerId != null) {
        try {
          Object referenceId = readId(meta(owning.targetType()), reference);
          if (ownerIdsEqual(referenceId, ownerId)) return candidate;
        } catch (RuntimeException ignored) {
          // Uninitialized proxies may not expose a readable id yet.
        }
      }
    }
    return null;
  }

  private static boolean ownerIdsEqual(Object left, Object right) {
    if (left == right) return true;
    if (left == null || right == null) return false;
    if (left instanceof Number a && right instanceof Number b) {
      return a.longValue() == b.longValue();
    }
    return left.equals(right);
  }

  private Object createOwningLazyProxy(EntityMetadata targetMetadata, Object normalizedId) {
    Object proxy = LazyProxyFactory.create(targetMetadata.entityType(), null);
    metadataWriteId(targetMetadata, proxy, normalizedId);
    PersistenceContext.Entry proxyEntry =
        context.registerLazyProxy(proxy, targetMetadata, normalizedId, null);
    LazyToOneState state = new LazyToOneState(this, proxyEntry);
    proxyEntry.lazyToOne = state;
    LazyProxyFactory.attach(proxy, state);
    return proxy;
  }

  private void metadataWriteId(EntityMetadata metadata, Object entity, Object id) {
    writeId(metadata, entity, id);
  }

  PersistenceContext persistenceContext() {
    return context;
  }

  void initializeLazyToOne(LazyToOneState state) {
    PersistenceContext.Entry entry = state.entry;
    EntityMetadata metadata = entry.metadata;
    if (state.inverse) {
      RelationInfo owning = state.inverseRelation;
      String table = factory.dialect().quoteIdentifier(metadata.tableName());
      String fkCol = factory.dialect().quoteIdentifier(owning.joinColumn());
      String query =
          "SELECT " + selectColumns(metadata, null) + " FROM " + table + " WHERE " + fkCol + " = ?";
      recordQuery();
      Map<String, Object> fkValues = new LinkedHashMap<>();
      Optional<Object> found =
          sql.queryOne(
              query,
              row -> {
                populateBasic(metadata, entry.entity, row, fkValues);
                return Boolean.TRUE;
              },
              state.inverseOwnerId);
      if (found.isEmpty()) {
        throw new PersistenceException(
            "lazy to-one target not found: "
                + metadata.entityType().getSimpleName()
                + " for inverse owner "
                + state.inverseOwnerId);
      }
      Object id = normalizeId(metadata, readId(metadata, entry.entity));
      entry.id = id;
      context.putIdentity(entry);
      applyToOneRelations(metadata, entry.entity, fkValues, entry);
      createCollectionProxies(entry, metadata);
      initializeEagerCollections(metadata, List.of(entry));
      snapshot(entry);
      invokeCallbacks(metadata, entry.entity, LifecycleEvent.POST_LOAD);
      return;
    }
    recordQuery();
    Map<String, Object> fkValues = new LinkedHashMap<>();
    boolean found =
        sql.queryOne(
                selectSql(metadata, null),
                row -> {
                  populateBasic(metadata, entry.entity, row, fkValues);
                  return Boolean.TRUE;
                },
                entry.id)
            .isPresent();
    if (!found) {
      throw new PersistenceException(
          "lazy to-one target not found: "
              + metadata.entityType().getSimpleName()
              + "["
              + entry.id
              + "]");
    }
    applyToOneRelations(metadata, entry.entity, fkValues, entry);
    createCollectionProxies(entry, metadata);
    initializeEagerCollections(metadata, List.of(entry));
    snapshot(entry);
    invokeCallbacks(metadata, entry.entity, LifecycleEvent.POST_LOAD);
  }

  @SuppressWarnings("unchecked")
  private static <T> T cast(Object value) {
    return (T) value;
  }

  private Object normalizeId(EntityMetadata metadata, Object id) {
    Objects.requireNonNull(id, "id");
    Class<?> type = metadata.id().javaType();
    if (type == long.class || type == Long.class) {
      if (id instanceof Number n) return n.longValue();
      return Long.parseLong(id.toString());
    }
    if (type == int.class || type == Integer.class) {
      if (id instanceof Number n) return n.intValue();
      return Integer.parseInt(id.toString());
    }
    if (type == String.class) return id.toString();
    if (type.isInstance(id)) return id;
    throw new PersistenceException("unsupported identifier type " + type.getName());
  }

  private Object readId(EntityMetadata metadata, Object entity) {
    Object id = metadata.readField(entity, metadata.field(metadata.id().fieldName()));
    return id == null ? null : normalizeId(metadata, id);
  }

  private void writeId(EntityMetadata metadata, Object entity, Object id) {
    Class<?> type = metadata.id().javaType();
    Object converted;
    if (type == long.class || type == Long.class) converted = ((Number) id).longValue();
    else if (type == int.class || type == Integer.class) converted = ((Number) id).intValue();
    else if (type == String.class) converted = id.toString();
    else converted = id;
    metadata.writeField(entity, metadata.field(metadata.id().fieldName()), converted);
  }

  private void createCollectionProxies(PersistenceContext.Entry entry, EntityMetadata metadata) {
    for (RelationInfo relation : metadata.relations()) {
      if (relation.kind() != RelationKind.ONE_TO_MANY
          && relation.kind() != RelationKind.MANY_TO_MANY) continue;
      Field field = metadata.field(relation.fieldName());
      PersistenceContext.LazyCollection lazy =
          new PersistenceContext.LazyCollection(entry, relation);
      Collection<Object> delegate =
          Set.class.isAssignableFrom(field.getType()) ? new LinkedHashSet<>() : new ArrayList<>();
      lazy.delegate = delegate;
      Class<?>[] interfaces =
          field.getType().isInterface()
              ? new Class<?>[] {field.getType()}
              : new Class<?>[] {List.class};
      if (Set.class.isAssignableFrom(field.getType()) && interfaces[0] == List.class)
        interfaces[0] = Set.class;
      Object proxy =
          Proxy.newProxyInstance(
              Collection.class.getClassLoader(),
              interfaces,
              (p, method, args) -> {
                String name = method.getName();
                if (name.equals("hashCode")) return System.identityHashCode(p);
                if (name.equals("equals")) return p == args[0];
                ensureLazyInitialized(entry, metadata, relation, lazy);
                try {
                  return method.invoke(lazy.delegate, args);
                } catch (InvocationTargetException ex) {
                  throw ex.getTargetException();
                }
              });
      lazy.proxy = proxy;
      entry.lazyCollections.put(relation.fieldName(), lazy);
      metadata.writeField(entry.entity, field, proxy);
    }
  }

  private void ensureLazyInitialized(
      PersistenceContext.Entry entry,
      EntityMetadata metadata,
      RelationInfo relation,
      PersistenceContext.LazyCollection lazy) {
    if (lazy.initialized) return;
    if (!context.isActive() || entry.detached || context.entryOf(entry.entity) != entry) {
      throw new LazyInitializationException(
          "lazy relation '"
              + relation.fieldName()
              + "' accessed outside active PersistenceContext");
    }
    List<PersistenceContext.Entry> owners = new ArrayList<>();
    for (PersistenceContext.Entry candidate : context.managedEntries()) {
      if (!candidate.metadata.entityType().equals(metadata.entityType())) continue;
      PersistenceContext.LazyCollection candidateLazy =
          candidate.lazyCollections.get(relation.fieldName());
      if (candidateLazy != null && !candidateLazy.initialized) owners.add(candidate);
    }
    if (!owners.contains(entry)) owners.add(entry);
    loadCollectionRelation(metadata, relation, owners);
    if (!lazy.initialized) {
      lazy.delegate.clear();
      lazy.initialized = true;
    }
    if (entry.snapshot.get("coll:" + relation.fieldName()) == null) {
      entry.snapshot.put(
          "coll:" + relation.fieldName(), collectionIds(entry.metadata, relation, lazy.delegate));
    }
  }

  void ensureCollectionLoadedInternal(PersistenceContext.Entry entry, RelationInfo relation) {
    PersistenceContext.LazyCollection lazy = entry.lazyCollections.get(relation.fieldName());
    if (lazy != null) ensureLazyInitialized(entry, entry.metadata, relation, lazy);
  }

  private void initializeEagerCollections(
      EntityMetadata metadata, List<PersistenceContext.Entry> entries) {
    if (entries.isEmpty()) return;
    for (RelationInfo relation : metadata.relations()) {
      if ((relation.kind() != RelationKind.ONE_TO_MANY
              && relation.kind() != RelationKind.MANY_TO_MANY)
          || relation.fetch() != FetchType.EAGER) continue;
      List<PersistenceContext.Entry> owners = new ArrayList<>();
      for (PersistenceContext.Entry entry : entries) {
        if (entry.metadata.entityType().equals(metadata.entityType())) {
          PersistenceContext.LazyCollection lazy = entry.lazyCollections.get(relation.fieldName());
          if (lazy != null && !lazy.initialized) owners.add(entry);
        }
      }
      if (!owners.isEmpty()) loadCollectionRelation(metadata, relation, owners);
    }
  }

  private void loadCollectionRelation(
      EntityMetadata ownerMetadata, RelationInfo relation, List<PersistenceContext.Entry> owners) {
    relationBatchLoads.incrementAndGet();
    List<Object> ownerIds = new ArrayList<>();
    for (PersistenceContext.Entry owner : owners) if (owner.id != null) ownerIds.add(owner.id);
    if (ownerIds.isEmpty()) {
      for (PersistenceContext.Entry owner : owners) markCollection(owner, relation, List.of());
      return;
    }
    if (relation.kind() == RelationKind.ONE_TO_MANY) {
      loadOneToMany(ownerMetadata, relation, owners, ownerIds);
    } else {
      loadManyToMany(ownerMetadata, relation, owners, ownerIds);
    }
  }

  private void loadOneToMany(
      EntityMetadata ownerMetadata,
      RelationInfo relation,
      List<PersistenceContext.Entry> owners,
      List<Object> ownerIds) {
    EntityMetadata targetMetadata = meta(relation.targetType());
    String mappedBy = relation.mappedBy();
    if (mappedBy.isEmpty())
      throw new PersistenceException("OneToMany requires mappedBy: " + relation.fieldName());
    RelationInfo targetRelation = targetMetadata.relation(mappedBy);
    String fkColumn =
        targetRelation != null && isOwningToOne(targetRelation)
            ? targetRelation.joinColumn()
            : columnForField(targetMetadata, mappedBy);
    if (fkColumn == null)
      throw new PersistenceException("cannot resolve mappedBy column: " + mappedBy);
    String aliasedTargetColumns = selectColumns(targetMetadata, "t");
    String table = factory.dialect().quoteIdentifier(targetMetadata.tableName());
    String fkQualified = "t." + factory.dialect().quoteIdentifier(fkColumn);
    int batchSize = Math.max(1, factory.batchSize());
    Map<Object, List<Object>> grouped = new LinkedHashMap<>();
    List<PersistenceContext.Entry> loadedTargets = new ArrayList<>();
    Class<?> ownerIdType = ownerMetadata.id().javaType();
    for (int offset = 0; offset < ownerIds.size(); offset += batchSize) {
      List<Object> chunk = ownerIds.subList(offset, Math.min(ownerIds.size(), offset + batchSize));
      String placeholders = String.join(", ", java.util.Collections.nCopies(chunk.size(), "?"));
      String query =
          "SELECT "
              + aliasedTargetColumns
              + ", "
              + fkQualified
              + " AS __lithe_owner_id FROM "
              + table
              + " t WHERE "
              + fkQualified
              + " IN ("
              + placeholders
              + ")";
      recordQuery();
      sql.query(
          query,
          rr -> {
            Object ownerId =
                normalizeOwnerId(ownerIdType, readColumn(rr, "__lithe_owner_id", ownerIdType));
            Map<String, Object> fkValues = new LinkedHashMap<>();
            Object target = materializeRow(targetMetadata, rr, fkValues, loadedTargets);
            if (target != null)
              grouped.computeIfAbsent(ownerId, k -> new ArrayList<>()).add(target);
            return null;
          },
          chunk.toArray());
    }
    for (PersistenceContext.Entry targetEntry : loadedTargets) {
      applyLazyProxiesAndSnapshot(targetEntry);
    }
    initializeEagerCollections(targetMetadata, loadedTargets);
    for (PersistenceContext.Entry owner : owners) {
      List<Object> values =
          grouped.getOrDefault(normalizeOwnerId(ownerIdType, owner.id), List.of());
      markCollection(owner, relation, values);
    }
  }

  private void loadManyToMany(
      EntityMetadata ownerMetadata,
      RelationInfo relation,
      List<PersistenceContext.Entry> owners,
      List<Object> ownerIds) {
    EntityMetadata targetMetadata = meta(relation.targetType());
    boolean inverse = !relation.mappedBy().isEmpty();
    String joinTable;
    String ownerJoinColumn;
    String targetJoinColumn;
    if (inverse) {
      RelationInfo owningRelation = targetMetadata.relation(relation.mappedBy());
      if (owningRelation == null
          || owningRelation.kind() != RelationKind.MANY_TO_MANY
          || !owningRelation.mappedBy().isEmpty()) {
        throw new PersistenceException("invalid mappedBy for ManyToMany: " + relation.mappedBy());
      }
      joinTable = owningRelation.joinTable();
      ownerJoinColumn = owningRelation.inverseJoinColumnName();
      targetJoinColumn = owningRelation.joinColumnName();
    } else {
      joinTable = relation.joinTable();
      ownerJoinColumn = relation.joinColumnName();
      targetJoinColumn = relation.inverseJoinColumnName();
    }
    String jt = factory.dialect().quoteIdentifier(joinTable);
    String ownerCol = factory.dialect().quoteIdentifier(ownerJoinColumn);
    String targetCol = factory.dialect().quoteIdentifier(targetJoinColumn);
    String targetIdCol = factory.dialect().quoteIdentifier(targetMetadata.id().columnName());
    int batchSize = Math.max(1, factory.batchSize());
    Map<Object, Map<Object, Object>> grouped = new LinkedHashMap<>();
    List<PersistenceContext.Entry> loadedTargets = new ArrayList<>();
    Class<?> ownerIdType = ownerMetadata.id().javaType();
    Class<?> targetIdType = targetMetadata.id().javaType();
    for (int offset = 0; offset < ownerIds.size(); offset += batchSize) {
      List<Object> chunk = ownerIds.subList(offset, Math.min(ownerIds.size(), offset + batchSize));
      String placeholders = String.join(", ", java.util.Collections.nCopies(chunk.size(), "?"));
      String query =
          "SELECT "
              + selectColumns(targetMetadata, "t")
              + ", jt."
              + ownerCol
              + " AS __lithe_owner_id FROM "
              + jt
              + " jt JOIN "
              + factory.dialect().quoteIdentifier(targetMetadata.tableName())
              + " t ON jt."
              + targetCol
              + " = t."
              + targetIdCol
              + " WHERE jt."
              + ownerCol
              + " IN ("
              + placeholders
              + ")";
      recordQuery();
      sql.query(
          query,
          rr -> {
            Object ownerId =
                normalizeOwnerId(ownerIdType, readColumn(rr, "__lithe_owner_id", ownerIdType));
            Map<String, Object> fkValues = new LinkedHashMap<>();
            Object target = materializeRow(targetMetadata, rr, fkValues, loadedTargets);
            if (target != null) {
              Object targetId = normalizeOwnerId(targetIdType, readId(targetMetadata, target));
              grouped
                  .computeIfAbsent(ownerId, k -> new LinkedHashMap<>())
                  .putIfAbsent(targetId, target);
            }
            return null;
          },
          chunk.toArray());
    }
    for (PersistenceContext.Entry targetEntry : loadedTargets)
      applyLazyProxiesAndSnapshot(targetEntry);
    initializeEagerCollections(targetMetadata, loadedTargets);
    for (PersistenceContext.Entry owner : owners) {
      Object ownerId = normalizeOwnerId(ownerIdType, owner.id);
      Map<Object, Object> mapped = grouped.getOrDefault(ownerId, Map.of());
      List<Object> values = new ArrayList<>(mapped.values());
      markCollection(owner, relation, values);
      for (Object target : values)
        syncOppositeCollection(ownerMetadata, relation, owner.entity, target, true);
    }
  }

  private void syncOppositeCollection(
      EntityMetadata entityMetadata,
      RelationInfo relation,
      Object sourceEntity,
      Object targetEntity,
      boolean add) {
    EntityMetadata targetMetadata = meta(relation.targetType());
    RelationInfo targetRelation;
    if (!relation.mappedBy().isEmpty()) {
      targetRelation = targetMetadata.relation(relation.mappedBy());
    } else {
      targetRelation = null;
      for (RelationInfo candidate : targetMetadata.relations()) {
        if (candidate.kind() == relation.kind()
            && candidate.mappedBy().equals(relation.fieldName())) {
          targetRelation = candidate;
          break;
        }
      }
    }
    if (targetRelation == null) return;
    PersistenceContext.Entry targetEntry = context.entryOf(targetEntity);
    if (targetEntry == null) return;
    PersistenceContext.LazyCollection lazy =
        targetEntry.lazyCollections.get(targetRelation.fieldName());
    Collection<Object> collection = null;
    if (lazy != null) {
      if (!lazy.initialized) return;
      collection = lazy.delegate;
    } else {
      Object current =
          targetMetadata.readField(targetEntity, targetMetadata.field(targetRelation.fieldName()));
      if (current instanceof Collection<?> existing && !Proxy.isProxyClass(existing.getClass())) {
        @SuppressWarnings("unchecked")
        Collection<Object> cast = (Collection<Object>) existing;
        collection = cast;
      }
    }
    if (collection == null) return;
    if (add) {
      if (!collection.contains(sourceEntity)) collection.add(sourceEntity);
    } else {
      collection.remove(sourceEntity);
    }
  }

  private Object normalizeOwnerId(Object type, Object value) {
    if (value == null) return null;
    if (type == long.class || type == Long.class) return ((Number) value).longValue();
    if (type == int.class || type == Integer.class) return ((Number) value).intValue();
    return value;
  }

  private void applyLazyProxiesAndSnapshot(PersistenceContext.Entry entry) {
    if (entry.lazyCollections.isEmpty()) createCollectionProxies(entry, entry.metadata);
    snapshot(entry);
  }

  private void markCollection(
      PersistenceContext.Entry owner, RelationInfo relation, List<Object> values) {
    PersistenceContext.LazyCollection lazy = owner.lazyCollections.get(relation.fieldName());
    if (lazy == null) {
      Field field = owner.metadata.field(relation.fieldName());
      Collection<Object> collection =
          Set.class.isAssignableFrom(field.getType()) ? new LinkedHashSet<>() : new ArrayList<>();
      collection.addAll(values);
      owner.metadata.writeField(owner.entity, field, collection);
      if (owner.snapshot.get("coll:" + relation.fieldName()) == null) {
        owner.snapshot.put(
            "coll:" + relation.fieldName(), collectionIds(owner.metadata, relation, collection));
      }
      return;
    }
    lazy.delegate.clear();
    lazy.delegate.addAll(values);
    lazy.initialized = true;
    if (owner.snapshot.get("coll:" + relation.fieldName()) == null) {
      owner.snapshot.put(
          "coll:" + relation.fieldName(), collectionIds(owner.metadata, relation, lazy.delegate));
    }
  }

  private List<Object> collectionIds(
      EntityMetadata ownerMetadata, RelationInfo relation, Collection<?> collection) {
    if (collection == null) return List.of();
    EntityMetadata targetMetadata = meta(relation.targetType());
    List<Object> ids = new ArrayList<>();
    for (Object item : collection) {
      if (item != null) ids.add(readId(targetMetadata, item));
    }
    return ids;
  }

  private String columnForField(EntityMetadata metadata, String fieldName) {
    for (ColumnInfo column : metadata.columns())
      if (column.fieldName().equals(fieldName)) return column.columnName();
    for (EmbeddedInfo embedded : metadata.embeddeds()) {
      for (ColumnInfo column : embedded.columns())
        if (column.fieldName().equals(fieldName)) return column.columnName();
    }
    return null;
  }

  private Object materializeRow(
      EntityMetadata metadata,
      ResultRow row,
      Map<String, Object> fkValues,
      List<PersistenceContext.Entry> loaded) {
    Object entity = materializeBasic(metadata, row, fkValues);
    Object id = normalizeId(metadata, readId(metadata, entity));
    PersistenceContext.Entry existing = context.entryByKey(metadata.entityType(), id);
    if (existing != null && existing.state != EntityState.REMOVED) {
      if (existing.lazyToOne != null && !existing.lazyToOne.initialized) {
        populateBasic(metadata, existing.entity, row, fkValues);
        existing.id = id;
        context.putIdentity(existing);
        existing.lazyToOne.initialized = true;
        applyToOneRelations(metadata, existing.entity, fkValues, existing);
        if (existing.lazyCollections.isEmpty()) createCollectionProxies(existing, metadata);
        loaded.add(existing);
        invokeCallbacks(metadata, existing.entity, LifecycleEvent.POST_LOAD);
      }
      return existing.entity;
    }
    PersistenceContext.Entry entry = context.registerManaged(entity, metadata, id);
    applyToOneRelations(metadata, entity, fkValues, entry);
    createCollectionProxies(entry, metadata);
    loaded.add(entry);
    invokeCallbacks(metadata, entity, LifecycleEvent.POST_LOAD);
    return entity;
  }

  // ------------------------------------------------------------------ snapshot and dirty checking

  private void snapshot(PersistenceContext.Entry entry) {
    EntityMetadata metadata = entry.metadata;
    Object entity = entry.entity;
    Map<String, Object> snap = new LinkedHashMap<>();
    snap.put(
        "__id", copyValue(metadata.readField(entity, metadata.field(metadata.id().fieldName()))));
    if (metadata.version() != null) {
      snap.put(
          "__version",
          copyValue(metadata.readField(entity, metadata.field(metadata.version().fieldName()))));
    }
    for (ColumnInfo column : metadata.columns()) {
      snap.put(
          column.fieldName(),
          copyValue(metadata.readField(entity, metadata.field(column.fieldName()))));
    }
    for (EmbeddedInfo embedded : metadata.embeddeds()) {
      Field embeddedField = metadata.field(embedded.fieldName());
      Object embeddedObject = metadata.readField(entity, embeddedField);
      for (ColumnInfo column : embedded.columns()) {
        Object value =
            embeddedObject == null
                ? null
                : readNested(embeddedObject, embedded.embeddableType(), column.fieldName());
        snap.put(embedded.fieldName() + "." + column.fieldName(), copyValue(value));
      }
    }
    for (RelationInfo relation : metadata.relations()) {
      if (isOwningToOne(relation)) {
        Object target = metadata.readField(entity, metadata.field(relation.fieldName()));
        Object targetId = target == null ? null : readId(meta(relation.targetType()), target);
        snap.put("rel:" + relation.fieldName(), targetId);
      } else if (relation.kind() == RelationKind.ONE_TO_MANY
          || relation.kind() == RelationKind.MANY_TO_MANY) {
        PersistenceContext.LazyCollection lazy = entry.lazyCollections.get(relation.fieldName());
        if (lazy != null && !lazy.initialized) {
          if (!snap.containsKey("coll:" + relation.fieldName()))
            snap.put("coll:" + relation.fieldName(), null);
        } else {
          Collection<?> collection =
              lazy != null ? lazy.delegate : fieldCollection(metadata, entity, relation);
          snap.put("coll:" + relation.fieldName(), collectionIds(metadata, relation, collection));
        }
      }
    }
    entry.snapshot = snap;
  }

  private static Collection<?> fieldCollection(
      EntityMetadata metadata, Object entity, RelationInfo relation) {
    Object value = metadata.readField(entity, metadata.field(relation.fieldName()));
    if (value instanceof Collection<?> collection) {
      if (Proxy.isProxyClass(collection.getClass())) return null;
      return collection;
    }
    return List.of();
  }

  private static Object readNested(Object target, Class<?> type, String fieldName) {
    try {
      Field field = findField(type, fieldName);
      return field.get(target);
    } catch (IllegalAccessException ex) {
      throw new MappingException("cannot read embedded field " + fieldName, ex);
    }
  }

  private static void writeNested(Object target, Class<?> type, String fieldName, Object value) {
    try {
      findField(type, fieldName).set(target, value);
    } catch (IllegalAccessException ex) {
      throw new MappingException("cannot write embedded field " + fieldName, ex);
    }
  }

  private List<ColumnValue> dirtyColumns(PersistenceContext.Entry entry) {
    EntityMetadata metadata = entry.metadata;
    Object entity = entry.entity;
    List<ColumnValue> result = new ArrayList<>();
    for (ColumnInfo column : metadata.columns()) {
      if (!column.updatable()) continue;
      Object current = metadata.readField(entity, metadata.field(column.fieldName()));
      Object original = entry.snapshot.get(column.fieldName());
      if (!valuesEqual(original, current))
        result.add(new ColumnValue(column.columnName(), current));
    }
    for (EmbeddedInfo embedded : metadata.embeddeds()) {
      Field embeddedField = metadata.field(embedded.fieldName());
      Object embeddedObject = metadata.readField(entity, embeddedField);
      for (ColumnInfo column : embedded.columns()) {
        if (!column.updatable()) continue;
        Object current =
            embeddedObject == null
                ? null
                : readNested(embeddedObject, embedded.embeddableType(), column.fieldName());
        Object original = entry.snapshot.get(embedded.fieldName() + "." + column.fieldName());
        if (!valuesEqual(original, current))
          result.add(new ColumnValue(column.columnName(), current));
      }
    }
    return result;
  }

  private List<ColumnValue> dirtyToOnes(PersistenceContext.Entry entry) {
    EntityMetadata metadata = entry.metadata;
    Object entity = entry.entity;
    List<ColumnValue> result = new ArrayList<>();
    for (RelationInfo relation : metadata.relations()) {
      if (!isOwningToOne(relation)) continue;
      Object target = metadata.readField(entity, metadata.field(relation.fieldName()));
      Object currentId = target == null ? null : readId(meta(relation.targetType()), target);
      Object originalId = entry.snapshot.get("rel:" + relation.fieldName());
      if (!Objects.equals(originalId, currentId)) {
        result.add(new ColumnValue(relation.joinColumn(), currentId));
      }
    }
    return result;
  }

  private static Object copyValue(Object value) {
    if (value instanceof byte[] bytes) return bytes.clone();
    return value;
  }

  private static boolean valuesEqual(Object left, Object right) {
    if (left == right) return true;
    if (left == null || right == null) return false;
    if (left instanceof byte[] a && right instanceof byte[] b) return java.util.Arrays.equals(a, b);
    if (left instanceof java.math.BigDecimal a && right instanceof java.math.BigDecimal b)
      return a.compareTo(b) == 0;
    return left.equals(right);
  }

  private record ColumnValue(String column, Object value) {}

  private record InsertPlan(
      EntityMetadata metadata,
      List<String> columns,
      Object[] values,
      String sql,
      boolean identity) {}

  private record UpdatePlan(String sql, Object[] params) {}

  private record UpdateExecution(
      PersistenceContext.Entry entry,
      EntityMetadata metadata,
      boolean hasVersion,
      Object newVersion,
      UpdatePlan plan) {}

  // ------------------------------------------------------------------ flush

  @Override
  public void flush() {
    requireOpen();
    if (closed) throw new PersistenceException("EntityManager is closed");
    List<PersistenceContext.Entry> newEntries = new ArrayList<>();
    for (PersistenceContext.Entry entry : context.managedEntries()) {
      if (entry.isNew && entry.state != EntityState.REMOVED) newEntries.add(entry);
    }
    insertNewEntities(newEntries);
    updateManagedEntities();
    deleteRemovedEntities();
  }

  private void insertNewEntities(List<PersistenceContext.Entry> newEntries) {
    Set<PersistenceContext.Entry> newSet = Collections.newSetFromMap(new IdentityHashMap<>());
    newSet.addAll(newEntries);
    Set<PersistenceContext.Entry> visiting = Collections.newSetFromMap(new IdentityHashMap<>());
    List<PersistenceContext.Entry> ordered = new ArrayList<>();
    for (PersistenceContext.Entry entry : newEntries) insertOrder(entry, newSet, visiting, ordered);
    int index = 0;
    while (index < ordered.size()) {
      PersistenceContext.Entry first = ordered.get(index);
      int end = index + 1;
      while (end < ordered.size() && ordered.get(end).metadata == first.metadata) end++;
      insertBatch(ordered.subList(index, end));
      index = end;
    }
    for (PersistenceContext.Entry entry : ordered) insertManyToManyRows(entry);
  }

  private void insertOrder(
      PersistenceContext.Entry entry,
      Set<PersistenceContext.Entry> newSet,
      Set<PersistenceContext.Entry> visiting,
      List<PersistenceContext.Entry> ordered) {
    if (ordered.contains(entry)) return;
    if (!visiting.add(entry))
      throw new PersistenceException("cyclic entity dependency during insert");
    for (RelationInfo relation : entry.metadata.relations()) {
      if (!isOwningToOne(relation)) continue;
      Object target =
          entry.metadata.readField(entry.entity, entry.metadata.field(relation.fieldName()));
      if (target == null) continue;
      PersistenceContext.Entry targetEntry = context.entryOf(target);
      if (targetEntry != null && targetEntry.isNew && targetEntry.state != EntityState.REMOVED) {
        if (!newSet.contains(targetEntry))
          throw new PersistenceException("unsaved related entity passed to persist");
        insertOrder(targetEntry, newSet, visiting, ordered);
      } else if (targetEntry == null && readId(meta(relation.targetType()), target) == null) {
        throw new PersistenceException(
            "related entity has no persistent id: " + relation.targetType().getSimpleName());
      }
    }
    visiting.remove(entry);
    ordered.add(entry);
  }

  private void insertBatch(List<PersistenceContext.Entry> entries) {
    if (entries.size() == 1) {
      insertSingle(entries.get(0));
      return;
    }
    List<InsertPlan> plans = new ArrayList<>(entries.size());
    for (PersistenceContext.Entry entry : entries) plans.add(prepareInsert(entry));
    InsertPlan first = plans.get(0);
    List<Object[]> params = new ArrayList<>(plans.size());
    for (InsertPlan plan : plans) {
      if (!plan.columns.equals(first.columns)) {
        throw new PersistenceException("incompatible insert column layout in batch");
      }
      params.add(plan.values);
    }
    batchStatements.incrementAndGet();
    if (first.identity) {
      GeneratedKeys keys =
          sql.batchInsertReturningKeys(first.sql, params, Math.max(1, factory.batchSize()));
      List<Map<String, Object>> rows = keys.rows();
      if (rows.size() != entries.size()) {
        throw new PersistenceException(
            "batch insert generated " + rows.size() + " keys for " + entries.size() + " rows");
      }
      inserts.addAndGet(entries.size());
      for (int i = 0; i < entries.size(); i++) {
        Object generated = firstGeneratedKey(rows.get(i));
        if (!(generated instanceof Number number)) {
          throw new PersistenceException("batch insert did not return a numeric generated key");
        }
        Object id = convertGeneratedId(first.metadata.id().javaType(), number.longValue());
        finishInsert(entries.get(i), first.metadata, id);
      }
    } else {
      int[] counts = sql.batchUpdate(first.sql, params, Math.max(1, factory.batchSize()));
      if (counts.length != entries.size()) {
        throw new PersistenceException(
            "batch insert returned " + counts.length + " counts for " + entries.size() + " rows");
      }
      inserts.addAndGet(entries.size());
      for (int i = 0; i < counts.length; i++) {
        if (counts[i] == 0) {
          throw new PersistenceException("insert affected 0 rows");
        }
        if (counts[i] != 1 && counts[i] != -2) {
          throw new PersistenceException("insert affected " + counts[i] + " rows");
        }
        finishInsert(entries.get(i), first.metadata, readId(first.metadata, entries.get(i).entity));
      }
    }
  }

  private static Object firstGeneratedKey(Map<String, Object> row) {
    for (Object value : row.values()) if (value != null) return value;
    return null;
  }

  private void insertSingle(PersistenceContext.Entry entry) {
    InsertPlan plan = prepareInsert(entry);
    Object id;
    if (plan.identity) {
      long generated = sql.insert(plan.sql, plan.values);
      id = convertGeneratedId(plan.metadata.id().javaType(), generated);
    } else {
      int affected = sql.update(plan.sql, plan.values);
      if (affected != 1) throw new PersistenceException("insert affected " + affected + " rows");
      id = readId(plan.metadata, entry.entity);
    }
    inserts.incrementAndGet();
    finishInsert(entry, plan.metadata, id);
  }

  private InsertPlan prepareInsert(PersistenceContext.Entry entry) {
    EntityMetadata metadata = entry.metadata;
    List<String> columns = new ArrayList<>();
    List<Object> values = new ArrayList<>();
    boolean identity = metadata.id().generation() == GenerationType.IDENTITY;
    if (metadata.version() != null
        && metadata.readField(entry.entity, metadata.field(metadata.version().fieldName()))
            == null) {
      Class<?> versionType = metadata.version().javaType();
      if (versionType == int.class || versionType == Integer.class) {
        metadata.writeField(entry.entity, metadata.field(metadata.version().fieldName()), 0);
      } else {
        metadata.writeField(entry.entity, metadata.field(metadata.version().fieldName()), 0L);
      }
    }
    if (!identity) {
      Object id = readId(metadata, entry.entity);
      if (id == null && metadata.id().generation() == GenerationType.SEQUENCE) {
        String sequenceName = metadata.idSequenceName();
        if (sequenceName == null || sequenceName.isBlank()) {
          sequenceName = metadata.tableName() + "_seq";
        }
        String nextValSql = factory.dialect().sequenceNextValSql(sequenceName);
        id = convertGeneratedId(metadata.id().javaType(), sql.queryForLong(nextValSql));
        writeId(metadata, entry.entity, id);
      }
      if (id == null) {
        throw new PersistenceException(
            "ASSIGNED id must not be null for " + metadata.entityType().getSimpleName());
      }
      columns.add(metadata.id().columnName());
      values.add(id);
    }
    if (metadata.version() != null) {
      columns.add(metadata.version().columnName());
      values.add(metadata.readField(entry.entity, metadata.field(metadata.version().fieldName())));
    }
    for (ColumnInfo column : metadata.columns()) {
      if (!column.insertable()) continue;
      columns.add(column.columnName());
      values.add(metadata.readField(entry.entity, metadata.field(column.fieldName())));
    }
    for (EmbeddedInfo embedded : metadata.embeddeds()) {
      Object embeddedObject =
          metadata.readField(entry.entity, metadata.field(embedded.fieldName()));
      for (ColumnInfo column : embedded.columns()) {
        if (!column.insertable()) continue;
        columns.add(column.columnName());
        values.add(
            embeddedObject == null
                ? null
                : readNested(embeddedObject, embedded.embeddableType(), column.fieldName()));
      }
    }
    for (RelationInfo relation : metadata.relations()) {
      if (!isOwningToOne(relation)) continue;
      Object target = metadata.readField(entry.entity, metadata.field(relation.fieldName()));
      Object fk = target == null ? null : readId(meta(relation.targetType()), target);
      if (target == null && relation.kind() == RelationKind.MANY_TO_ONE && !relation.optional()) {
        throw new PersistenceException("non-optional relation is null: " + relation.fieldName());
      }
      columns.add(relation.joinColumn());
      values.add(fk);
    }
    String table = factory.dialect().quoteIdentifier(metadata.tableName());
    StringBuilder insertSql = new StringBuilder("INSERT INTO ").append(table).append(" (");
    for (int i = 0; i < columns.size(); i++) {
      if (i > 0) insertSql.append(", ");
      insertSql.append(factory.dialect().quoteIdentifier(columns.get(i)));
    }
    insertSql.append(") VALUES (");
    for (int i = 0; i < columns.size(); i++) {
      if (i > 0) insertSql.append(", ");
      insertSql.append('?');
    }
    insertSql.append(')');
    return new InsertPlan(metadata, columns, values.toArray(), insertSql.toString(), identity);
  }

  private void finishInsert(PersistenceContext.Entry entry, EntityMetadata metadata, Object id) {
    if (!Objects.equals(readId(metadata, entry.entity), id)) {
      writeId(metadata, entry.entity, id);
    }
    entry.id = id;
    entry.isNew = false;
    entry.state = EntityState.MANAGED;
    context.putIdentity(entry);
    evict(metadata, entry.id);
    snapshot(entry);
    invokeCallbacks(metadata, entry.entity, LifecycleEvent.POST_PERSIST);
  }

  private void insertManyToManyRows(PersistenceContext.Entry entry) {
    EntityMetadata metadata = entry.metadata;
    for (RelationInfo relation : metadata.relations()) {
      if (relation.kind() != RelationKind.MANY_TO_MANY || !relation.mappedBy().isEmpty()) continue;
      Collection<?> collection = fieldCollection(metadata, entry.entity, relation);
      if (collection == null) continue;
      String jt = factory.dialect().quoteIdentifier(relation.joinTable());
      String ownerCol = factory.dialect().quoteIdentifier(relation.joinColumnName());
      String inverseCol = factory.dialect().quoteIdentifier(relation.inverseJoinColumnName());
      String insert = "INSERT INTO " + jt + " (" + ownerCol + ", " + inverseCol + ") VALUES (?, ?)";
      Map<Object, Object> targetsById = new LinkedHashMap<>();
      EntityMetadata targetMetadata = meta(relation.targetType());
      for (Object target : collection) {
        if (target == null) continue;
        PersistenceContext.Entry targetEntry = context.entryOf(target);
        if (targetEntry != null && targetEntry.isNew) {
          throw new PersistenceException(
              "unsaved target in ManyToMany collection: " + target.getClass().getSimpleName());
        }
        Object rawTargetId = readId(targetMetadata, target);
        if (rawTargetId == null) throw new PersistenceException("ManyToMany target has no id");
        Object targetId = normalizeId(targetMetadata, rawTargetId);
        targetsById.putIfAbsent(targetId, target);
      }
      List<Object> targetIds = new ArrayList<>();
      for (Map.Entry<Object, Object> targetEntry : targetsById.entrySet()) {
        sql.update(insert, entry.id, targetEntry.getKey());
        targetIds.add(targetEntry.getKey());
        syncOppositeCollection(metadata, relation, entry.entity, targetEntry.getValue(), true);
      }
      entry.snapshot.put("coll:" + relation.fieldName(), targetIds);
    }
  }

  private static Object convertGeneratedId(Class<?> type, long generated) {
    if (type == long.class || type == Long.class) return generated;
    if (type == int.class || type == Integer.class) return (int) generated;
    if (type == String.class) return Long.toString(generated);
    throw new PersistenceException("unsupported generated id type: " + type.getName());
  }

  private void updateManagedEntities() {
    List<UpdateExecution> executions = new ArrayList<>();
    for (PersistenceContext.Entry entry : new ArrayList<>(context.managedEntries())) {
      if (entry.isNew || entry.state == EntityState.REMOVED) continue;
      if (entry.lazyToOne != null && !entry.lazyToOne.initialized) continue;
      EntityMetadata metadata = entry.metadata;
      List<ColumnValue> dirty = new ArrayList<>(dirtyColumns(entry));
      dirty.addAll(dirtyToOnes(entry));
      if (!dirty.isEmpty()) {
        invokeCallbacks(metadata, entry.entity, LifecycleEvent.PRE_UPDATE);
        dirty = new ArrayList<>(dirtyColumns(entry));
        dirty.addAll(dirtyToOnes(entry));
      }
      boolean hasVersion = metadata.version() != null;
      Object oldVersion = hasVersion ? entry.snapshot.get("__version") : null;
      Object newVersion = oldVersion;
      UpdatePlan plan = null;
      if (!dirty.isEmpty()) {
        String table = factory.dialect().quoteIdentifier(metadata.tableName());
        String idColumn = factory.dialect().quoteIdentifier(metadata.id().columnName());
        StringBuilder update = new StringBuilder("UPDATE ").append(table).append(" SET ");
        List<Object> params = new ArrayList<>();
        int index = 0;
        for (ColumnValue column : dirty) {
          if (index++ > 0) update.append(", ");
          update.append(factory.dialect().quoteIdentifier(column.column())).append(" = ?");
          params.add(column.value());
        }
        if (hasVersion) {
          update
              .append(", ")
              .append(factory.dialect().quoteIdentifier(metadata.version().columnName()))
              .append(" = ?");
          newVersion = incrementVersion(oldVersion);
          params.add(newVersion);
        }
        update.append(" WHERE ").append(idColumn).append(" = ?");
        params.add(entry.id);
        if (hasVersion) {
          update
              .append(" AND ")
              .append(factory.dialect().quoteIdentifier(metadata.version().columnName()))
              .append(" = ?");
          params.add(oldVersion);
        }
        plan = new UpdatePlan(update.toString(), params.toArray());
      }
      executions.add(new UpdateExecution(entry, metadata, hasVersion, newVersion, plan));
    }
    int index = 0;
    while (index < executions.size()) {
      UpdateExecution execution = executions.get(index);
      int end = index + 1;
      if (execution.plan != null) {
        while (end < executions.size()) {
          UpdateExecution candidate = executions.get(end);
          if (candidate.plan == null || !candidate.plan.sql.equals(execution.plan.sql)) break;
          end++;
        }
      }
      if (execution.plan != null) {
        if (end - index > 1) {
          List<Object[]> batch = new ArrayList<>(end - index);
          for (int i = index; i < end; i++) batch.add(executions.get(i).plan.params);
          batchStatements.incrementAndGet();
          updates.addAndGet(end - index);
          int[] counts =
              sql.batchUpdate(execution.plan.sql, batch, Math.max(1, factory.batchSize()));
          if (counts.length != end - index) {
            throw new PersistenceException(
                "batch update returned "
                    + counts.length
                    + " counts for "
                    + (end - index)
                    + " rows");
          }
          for (int i = 0; i < counts.length; i++)
            checkUpdateCount(executions.get(index + i), counts[i]);
        } else {
          updates.incrementAndGet();
          int affected = sql.update(execution.plan.sql, execution.plan.params);
          checkUpdateCount(execution, affected);
        }
      }
      for (int i = index; i < end; i++) {
        UpdateExecution applied = executions.get(i);
        if (applied.plan != null) {
          if (applied.hasVersion) {
            applied.metadata.writeField(
                applied.entry.entity,
                applied.metadata.field(applied.metadata.version().fieldName()),
                applied.newVersion);
          }
          evict(applied.metadata, applied.entry.id);
        }
        flushManyToManyChanges(applied.entry);
        flushOrphanRemoval(applied.entry);
        snapshot(applied.entry);
        if (applied.plan != null) {
          invokeCallbacks(applied.metadata, applied.entry.entity, LifecycleEvent.POST_UPDATE);
        }
      }
      index = end;
    }
  }

  private void checkUpdateCount(UpdateExecution execution, int affected) {
    if (affected == 0) {
      throw new OptimisticLockException(
          "optimistic lock conflict for "
              + execution.metadata.entityType().getSimpleName()
              + "["
              + execution.entry.id
              + "]");
    }
    if (affected != 1 && affected != -2) {
      throw new PersistenceException("update affected " + affected + " rows");
    }
  }

  private Object incrementVersion(Object oldVersion) {
    if (oldVersion instanceof Integer i) return i + 1;
    if (oldVersion instanceof Long l) return l + 1;
    if (oldVersion instanceof Short s) return (short) (s + 1);
    if (oldVersion == null) return 0;
    throw new PersistenceException("unsupported @Version type: " + oldVersion.getClass().getName());
  }

  private void flushManyToManyChanges(PersistenceContext.Entry entry) {
    EntityMetadata metadata = entry.metadata;
    for (RelationInfo relation : metadata.relations()) {
      if (relation.kind() != RelationKind.MANY_TO_MANY || !relation.mappedBy().isEmpty()) continue;
      PersistenceContext.LazyCollection lazy = entry.lazyCollections.get(relation.fieldName());
      if (lazy != null && !lazy.initialized) continue;
      Collection<?> current =
          lazy != null ? lazy.delegate : fieldCollection(metadata, entry.entity, relation);
      if (current == null) current = List.of();
      EntityMetadata targetMetadata = meta(relation.targetType());
      Map<Object, Object> currentById = new LinkedHashMap<>();
      for (Object target : new ArrayList<>(current)) {
        if (target == null) continue;
        PersistenceContext.Entry targetEntry = context.entryOf(target);
        if (targetEntry != null && targetEntry.isNew) {
          throw new PersistenceException(
              "unsaved target in ManyToMany collection: " + target.getClass().getSimpleName());
        }
        Object rawTargetId = readId(targetMetadata, target);
        if (rawTargetId == null) throw new PersistenceException("ManyToMany target has no id");
        Object targetId = normalizeId(targetMetadata, rawTargetId);
        currentById.putIfAbsent(targetId, target);
      }
      Set<Object> originalIds = new LinkedHashSet<>();
      List<Object> snapshotIds = castList(entry.snapshot.get("coll:" + relation.fieldName()));
      if (snapshotIds != null) {
        for (Object id : snapshotIds) if (id != null) originalIds.add(id);
      }
      Set<Object> currentIds = currentById.keySet();
      if (originalIds.equals(currentIds)) continue;
      String jt = factory.dialect().quoteIdentifier(relation.joinTable());
      String ownerCol = factory.dialect().quoteIdentifier(relation.joinColumnName());
      String inverseCol = factory.dialect().quoteIdentifier(relation.inverseJoinColumnName());
      for (Object oldId : originalIds) {
        if (currentIds.contains(oldId)) continue;
        sql.update(
            "DELETE FROM " + jt + " WHERE " + ownerCol + " = ? AND " + inverseCol + " = ?",
            entry.id,
            oldId);
        PersistenceContext.Entry removedTarget = context.entryByKey(relation.targetType(), oldId);
        if (removedTarget != null) {
          syncOppositeCollection(metadata, relation, entry.entity, removedTarget.entity, false);
        }
      }
      for (Map.Entry<Object, Object> added : currentById.entrySet()) {
        if (originalIds.contains(added.getKey())) continue;
        sql.update(
            "INSERT INTO " + jt + " (" + ownerCol + ", " + inverseCol + ") VALUES (?, ?)",
            entry.id,
            added.getKey());
        syncOppositeCollection(metadata, relation, entry.entity, added.getValue(), true);
      }
      entry.snapshot.put("coll:" + relation.fieldName(), new ArrayList<>(currentById.keySet()));
    }
  }

  private void flushOrphanRemoval(PersistenceContext.Entry entry) {
    EntityMetadata metadata = entry.metadata;
    boolean guarded = removing.add(entry.entity);
    try {
      for (RelationInfo relation : metadata.relations()) {
        if (!relation.orphanRemoval()) continue;
        if (relation.kind() == RelationKind.ONE_TO_MANY) {
          PersistenceContext.LazyCollection lazy = entry.lazyCollections.get(relation.fieldName());
          if (lazy != null && !lazy.initialized) continue;
          List<Object> originalIds = castList(entry.snapshot.get("coll:" + relation.fieldName()));
          if (originalIds == null) continue;
          Collection<?> current =
              lazy != null ? lazy.delegate : fieldCollection(metadata, entry.entity, relation);
          List<Object> currentIds =
              collectionIds(metadata, relation, current == null ? List.of() : current);
          for (Object oldId : originalIds) {
            if (oldId == null || currentIds.contains(oldId)) continue;
            removeOrphan(relation.targetType(), oldId);
          }
          entry.snapshot.put("coll:" + relation.fieldName(), currentIds);
        } else if (relation.kind() == RelationKind.ONE_TO_ONE && isOwningToOne(relation)) {
          Object oldId = entry.snapshot.get("rel:" + relation.fieldName());
          Object current = metadata.readField(entry.entity, metadata.field(relation.fieldName()));
          Object currentId = current == null ? null : readId(meta(relation.targetType()), current);
          if (oldId != null && !Objects.equals(oldId, currentId)) {
            removeOrphan(relation.targetType(), oldId);
          }
        } else if (relation.kind() == RelationKind.ONE_TO_ONE && !relation.mappedBy().isEmpty()) {
          Object current = metadata.readField(entry.entity, metadata.field(relation.fieldName()));
          PersistenceContext.Entry currentEntry = current == null ? null : context.entryOf(current);
          if (currentEntry != null
              && currentEntry.lazyToOne != null
              && !currentEntry.lazyToOne.initialized) {
            continue;
          }
          Object currentId =
              current == null
                  ? null
                  : currentEntry != null
                      ? rawId(currentEntry)
                      : readId(meta(relation.targetType()), current);
          EntityMetadata targetMetadata = meta(relation.targetType());
          RelationInfo owning = targetMetadata.relation(relation.mappedBy());
          if (owning == null || !isOwningToOne(owning)) {
            throw new PersistenceException(
                "invalid mappedBy for OneToOne orphanRemoval: " + relation.mappedBy());
          }
          recordQuery();
          String targetTable = factory.dialect().quoteIdentifier(targetMetadata.tableName());
          String fkCol = factory.dialect().quoteIdentifier(owning.joinColumn());
          String idCol = factory.dialect().quoteIdentifier(targetMetadata.id().columnName());
          List<Object> previousIds =
              sql.query(
                  "SELECT " + idCol + " FROM " + targetTable + " WHERE " + fkCol + " = ?",
                  row -> normalizeId(targetMetadata, row.getObject(1)),
                  entry.id);
          for (Object oldId : previousIds) {
            if (oldId != null && !Objects.equals(oldId, currentId)) {
              removeOrphan(relation.targetType(), oldId);
            }
          }
        }
      }
    } finally {
      if (guarded) removing.remove(entry.entity);
    }
  }

  private void removeOrphan(Class<?> targetType, Object oldId) {
    PersistenceContext.Entry child = context.entryByKey(targetType, oldId);
    if (child != null && child.state != EntityState.REMOVED) {
      remove(child.entity);
      return;
    }
    if (child == null) {
      Object loaded = find(targetType, oldId);
      if (loaded != null) remove(loaded);
    }
  }

  private static List<Object> castList(Object value) {
    if (value instanceof List<?> list) return new ArrayList<>(list);
    return null;
  }

  private void deleteRemovedEntities() {
    Set<PersistenceContext.Entry> done = Collections.newSetFromMap(new IdentityHashMap<>());
    Set<PersistenceContext.Entry> visiting = Collections.newSetFromMap(new IdentityHashMap<>());
    List<PersistenceContext.Entry> removed = new ArrayList<>();
    for (PersistenceContext.Entry entry : context.managedEntries())
      if (entry.state == EntityState.REMOVED) removed.add(entry);
    for (PersistenceContext.Entry entry : removed) deleteEntry(entry, removed, visiting, done);
  }

  private void deleteEntry(
      PersistenceContext.Entry entry,
      List<PersistenceContext.Entry> removed,
      Set<PersistenceContext.Entry> visiting,
      Set<PersistenceContext.Entry> done) {
    if (done.contains(entry)) return;
    if (!visiting.add(entry)) return;
    for (PersistenceContext.Entry other : removed) {
      if (other == entry || done.contains(other)) continue;
      for (RelationInfo relation : other.metadata.relations()) {
        if (!isOwningToOne(relation)) continue;
        Object target =
            other.metadata.readField(other.entity, other.metadata.field(relation.fieldName()));
        if (target == entry.entity) deleteEntry(other, removed, visiting, done);
      }
    }
    EntityMetadata metadata = entry.metadata;
    Set<String> cleanedJoinColumns = new LinkedHashSet<>();
    for (EntityMetadata candidateMetadata : factory.metadataRegistry().allMetadata()) {
      for (RelationInfo relation : candidateMetadata.relations()) {
        if (relation.kind() != RelationKind.MANY_TO_MANY || !relation.mappedBy().isEmpty())
          continue;
        if (candidateMetadata.entityType() == metadata.entityType()) {
          deleteJoinRows(
              relation.joinTable(), relation.joinColumnName(), entry.id, cleanedJoinColumns);
        }
        if (relation.targetType() == metadata.entityType()) {
          deleteJoinRows(
              relation.joinTable(), relation.inverseJoinColumnName(), entry.id, cleanedJoinColumns);
        }
      }
    }
    String deleteSql =
        "DELETE FROM "
            + factory.dialect().quoteIdentifier(metadata.tableName())
            + " WHERE "
            + factory.dialect().quoteIdentifier(metadata.id().columnName())
            + " = ?";
    sql.update(deleteSql, entry.id);
    deletes.incrementAndGet();
    evict(metadata, entry.id);
    context.removeEntry(entry);
    invokeCallbacks(metadata, entry.entity, LifecycleEvent.POST_REMOVE);
    visiting.remove(entry);
    done.add(entry);
  }

  private void deleteJoinRows(
      String joinTable, String column, Object id, Set<String> cleanedJoinColumns) {
    String key = joinTable + "\u0000" + column + "\u0000" + id;
    if (!cleanedJoinColumns.add(key)) return;
    String jt = factory.dialect().quoteIdentifier(joinTable);
    String col = factory.dialect().quoteIdentifier(column);
    sql.update("DELETE FROM " + jt + " WHERE " + col + " = ?", id);
  }

  private Object copyBasicToNew(EntityMetadata metadata, Object source) {
    Object target = metadata.newInstance();
    copyBasicFields(metadata, source, target);
    return target;
  }

  private void copyBasicFields(EntityMetadata metadata, Object source, Object target) {
    metadata.writeField(
        target,
        metadata.field(metadata.id().fieldName()),
        copyValue(metadata.readField(source, metadata.field(metadata.id().fieldName()))));
    if (metadata.version() != null) {
      metadata.writeField(
          target,
          metadata.field(metadata.version().fieldName()),
          copyValue(metadata.readField(source, metadata.field(metadata.version().fieldName()))));
    }
    for (ColumnInfo column : metadata.columns()) {
      metadata.writeField(
          target,
          metadata.field(column.fieldName()),
          copyValue(metadata.readField(source, metadata.field(column.fieldName()))));
    }
    for (EmbeddedInfo embedded : metadata.embeddeds()) {
      Object sourceEmbedded = metadata.readField(source, metadata.field(embedded.fieldName()));
      if (sourceEmbedded == null) {
        metadata.writeField(target, metadata.field(embedded.fieldName()), null);
        continue;
      }
      Object targetEmbedded = newInstance(embedded.embeddableType());
      for (ColumnInfo column : embedded.columns()) {
        Object value = readNested(sourceEmbedded, embedded.embeddableType(), column.fieldName());
        writeNested(
            targetEmbedded, embedded.embeddableType(), column.fieldName(), copyValue(value));
      }
      metadata.writeField(target, metadata.field(embedded.fieldName()), targetEmbedded);
    }
  }

  private void evict(EntityMetadata metadata, Object id) {
    SecondLevelCache cache = factory.secondLevelCache();
    if (cache != null) cache.evict(metadata.entityType(), id);
  }

  // access for SimpleOrmQuery
  EntityMetadata metadataOf(Class<?> type) {
    return meta(type);
  }

  SqlOperations sqlOperations() {
    return sql;
  }

  FactoryAccess factoryAccess() {
    return new FactoryAccess(factory);
  }

  static final class FactoryAccess {
    final EntityManagerFactory factory;

    FactoryAccess(EntityManagerFactory factory) {
      this.factory = factory;
    }
  }

  <T> T materializeQueryRow(Class<T> type, ResultRow row, List<PersistenceContext.Entry> loaded) {
    EntityMetadata metadata = meta(type);
    Map<String, Object> fkValues = new LinkedHashMap<>();
    Object entity = materializeRow(metadata, row, fkValues, loaded);
    return type.cast(entity);
  }

  void materializeFetchedTarget(
      EntityMetadata metadata,
      ResultRow row,
      String prefix,
      List<PersistenceContext.Entry> loaded) {
    String idColumn = prefix + metadata.id().columnName();
    if (row.isNull(idColumn)) return;
    Object id = normalizeId(metadata, row.get(idColumn, metadata.id().javaType()));
    PersistenceContext.Entry existing = context.entryByKey(metadata.entityType(), id);
    if (existing != null && existing.state != EntityState.REMOVED) {
      if (existing.lazyToOne != null && !existing.lazyToOne.initialized) {
        Map<String, Object> fkValues = new LinkedHashMap<>();
        populateBasicPrefixed(metadata, existing.entity, row, prefix, fkValues);
        existing.id = id;
        context.putIdentity(existing);
        existing.lazyToOne.initialized = true;
        applyToOneRelations(metadata, existing.entity, fkValues, existing);
        if (existing.lazyCollections.isEmpty()) createCollectionProxies(existing, metadata);
        if (!loaded.contains(existing)) loaded.add(existing);
        invokeCallbacks(metadata, existing.entity, LifecycleEvent.POST_LOAD);
      }
      return;
    }
    Object entity = metadata.newInstance();
    Map<String, Object> fkValues = new LinkedHashMap<>();
    populateBasicPrefixed(metadata, entity, row, prefix, fkValues);
    PersistenceContext.Entry entry = context.registerManaged(entity, metadata, id);
    applyToOneRelations(metadata, entity, fkValues, entry);
    createCollectionProxies(entry, metadata);
    if (!loaded.contains(entry)) loaded.add(entry);
    invokeCallbacks(metadata, entity, LifecycleEvent.POST_LOAD);
  }

  private void populateBasicPrefixed(
      EntityMetadata metadata,
      Object entity,
      ResultRow row,
      String prefix,
      Map<String, Object> fkValues) {
    writeFieldPrefixed(
        metadata, entity, metadata.id().columnName(), metadata.id().javaType(), prefix, row);
    if (metadata.version() != null) {
      writeFieldPrefixed(
          metadata,
          entity,
          metadata.version().columnName(),
          metadata.version().javaType(),
          prefix,
          row);
    }
    for (ColumnInfo column : metadata.columns()) {
      writeFieldPrefixed(metadata, entity, column.columnName(), column.javaType(), prefix, row);
    }
    for (EmbeddedInfo embedded : metadata.embeddeds()) {
      Field embeddedField = metadata.field(embedded.fieldName());
      Object embeddedObject = newInstance(embedded.embeddableType());
      for (ColumnInfo column : embedded.columns()) {
        Field nested = findField(embedded.embeddableType(), column.fieldName());
        Object value = readPrefixedColumn(row, prefix + column.columnName(), column.javaType());
        try {
          nested.set(embeddedObject, value);
        } catch (IllegalAccessException ex) {
          throw new MappingException("cannot set embedded field " + nested.getName(), ex);
        }
      }
      metadata.writeField(entity, embeddedField, embeddedObject);
    }
    for (RelationInfo relation : metadata.relations()) {
      if (isOwningToOne(relation)) {
        EntityMetadata targetMetadata = meta(relation.targetType());
        Object fk =
            readPrefixedColumn(row, prefix + relation.joinColumn(), targetMetadata.id().javaType());
        fkValues.put(relation.fieldName(), fk);
      }
    }
  }

  private void writeFieldPrefixed(
      EntityMetadata metadata,
      Object entity,
      String columnName,
      Class<?> type,
      String prefix,
      ResultRow row) {
    String fieldName = fieldNameForColumn(metadata, columnName);
    if (fieldName == null)
      throw new MappingException("metadata has no field for column " + columnName);
    Object value = readPrefixedColumn(row, prefix + columnName, type);
    metadata.writeField(entity, metadata.field(fieldName), value);
  }

  private Object readPrefixedColumn(ResultRow row, String column, Class<?> type) {
    if (row.isNull(column)) {
      if (type.isPrimitive())
        throw new MappingException("NULL column '" + column + "' for primitive type");
      return null;
    }
    return row.get(column, type);
  }

  void initializeFetchAssociations(
      Class<?> type, List<PersistenceContext.Entry> entries, Collection<String> associations) {
    if (associations == null || associations.isEmpty()) return;
    EntityMetadata metadata = meta(type);
    for (String field : associations) {
      RelationInfo relation = metadata.relation(field);
      if (relation == null) {
        throw new PersistenceException("unknown relation for fetch: " + field);
      }
      if (relation.kind() == RelationKind.ONE_TO_MANY
          || relation.kind() == RelationKind.MANY_TO_MANY) {
        for (PersistenceContext.Entry entry : entries) {
          if (!entry.metadata.entityType().equals(metadata.entityType())) continue;
          PersistenceContext.LazyCollection lazy = entry.lazyCollections.get(field);
          if (lazy != null && !lazy.initialized) {
            ensureLazyInitialized(entry, metadata, relation, lazy);
          }
        }
      } else {
        initializeFetchedToOne(metadata, entries, relation, field);
      }
    }
  }

  private void initializeFetchedToOne(
      EntityMetadata metadata,
      List<PersistenceContext.Entry> entries,
      RelationInfo relation,
      String field) {
    EntityMetadata targetMetadata = meta(relation.targetType());
    boolean owning = isOwningToOne(relation);
    Set<Object> targetIds = new LinkedHashSet<>();
    List<PersistenceContext.Entry> inverseTargets = new ArrayList<>();
    for (PersistenceContext.Entry entry : entries) {
      if (!entry.metadata.entityType().equals(metadata.entityType())) continue;
      Object value = metadata.readField(entry.entity, metadata.field(field));
      if (value == null) continue;
      PersistenceContext.Entry relationEntry = context.entryOf(value);
      if (relationEntry == null
          || relationEntry.lazyToOne == null
          || relationEntry.lazyToOne.initialized) {
        continue;
      }
      if (!owning) {
        inverseTargets.add(relationEntry);
        continue;
      }
      Object id = rawId(relationEntry);
      if (id == null) id = readId(targetMetadata, value);
      if (id != null) targetIds.add(normalizeId(targetMetadata, id));
    }
    if (!targetIds.isEmpty()) {
      int batchSize = Math.max(1, factory.batchSize());
      List<Object> ids = new ArrayList<>(targetIds);
      String table = factory.dialect().quoteIdentifier(targetMetadata.tableName());
      String idColumn = factory.dialect().quoteIdentifier(targetMetadata.id().columnName());
      List<PersistenceContext.Entry> loaded = new ArrayList<>();
      for (int offset = 0; offset < ids.size(); offset += batchSize) {
        List<Object> chunk = ids.subList(offset, Math.min(ids.size(), offset + batchSize));
        String placeholders = String.join(", ", Collections.nCopies(chunk.size(), "?"));
        String query =
            "SELECT "
                + selectColumns(targetMetadata, null)
                + " FROM "
                + table
                + " WHERE "
                + idColumn
                + " IN ("
                + placeholders
                + ")";
        recordQuery();
        sql.query(
            query,
            rr -> {
              materializeRow(targetMetadata, rr, new LinkedHashMap<>(), loaded);
              return null;
            },
            chunk.toArray());
      }
      initializeEagerCollections(targetMetadata, loaded);
    }
    for (PersistenceContext.Entry inverseEntry : inverseTargets) {
      if (inverseEntry.lazyToOne != null && !inverseEntry.lazyToOne.initialized) {
        inverseEntry.lazyToOne.ensureInitialized();
      }
    }
  }

  void finishQuery(Class<?> type, List<PersistenceContext.Entry> loaded) {
    EntityMetadata metadata = meta(type);
    initializeEagerCollections(metadata, loaded);
    for (PersistenceContext.Entry entry : loaded) {
      if (entry.snapshot.isEmpty()) snapshot(entry);
      EntityMetadata em = entry.metadata;
      SecondLevelCache cache = factory.secondLevelCache();
      if (cache != null && entry.id != null && em.relations().isEmpty()) {
        cache.put(em.entityType(), entry.id, copyBasicToNew(em, entry.entity));
      }
    }
  }
}
