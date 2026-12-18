package io.nova.data.orm;

import io.nova.data.orm.metadata.EntityMetadata;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Per-EntityManager persistence context with identity map and managed entity snapshots. */
public final class PersistenceContext {

  record EntityKey(Class<?> type, Object id) {}

  static final class Entry {
    final Object entity;
    final EntityMetadata metadata;
    Object id;
    EntityState state = EntityState.MANAGED;
    boolean isNew;
    boolean detached;
    Map<String, Object> snapshot = new LinkedHashMap<>();
    Map<String, LazyCollection> lazyCollections = new LinkedHashMap<>();
    LazyToOneState lazyToOne;

    Entry(Object entity, EntityMetadata metadata, Object id) {
      this.entity = entity;
      this.metadata = metadata;
      this.id = id;
    }
  }

  static final class LazyCollection {
    final Entry owner;
    final EntityMetadata.RelationInfo relation;
    boolean initialized;
    Object proxy;
    java.util.Collection<Object> delegate;

    LazyCollection(Entry owner, EntityMetadata.RelationInfo relation) {
      this.owner = owner;
      this.relation = relation;
    }
  }

  private final Map<EntityKey, Entry> identityMap = new LinkedHashMap<>();
  private final Map<Object, Entry> entries = new IdentityHashMap<>();
  private final java.util.List<Entry> orderedEntries = new java.util.ArrayList<>();
  private final Set<Object> detached = Collections.newSetFromMap(new IdentityHashMap<>());
  private boolean active = true;

  public PersistenceContext() {}

  public boolean isActive() {
    return active;
  }

  public int managedCount() {
    return entries.size();
  }

  Entry entryOf(Object entity) {
    return entries.get(entity);
  }

  Entry entryByKey(Class<?> type, Object id) {
    if (id == null) return null;
    return identityMap.get(new EntityKey(type, id));
  }

  Entry registerNew(Object entity, EntityMetadata metadata, Object id) {
    Entry entry = new Entry(entity, metadata, id);
    entry.isNew = true;
    entries.put(entity, entry);
    orderedEntries.add(entry);
    if (id != null) identityMap.put(new EntityKey(metadata.entityType(), id), entry);
    return entry;
  }

  // ordered registration for loaded entities
  private Entry registerLoaded(Object entity, EntityMetadata metadata, Object id) {
    Entry entry = new Entry(entity, metadata, id);
    entries.put(entity, entry);
    orderedEntries.add(entry);
    identityMap.put(new EntityKey(metadata.entityType(), id), entry);
    return entry;
  }

  Entry registerLazyProxy(Object entity, EntityMetadata metadata, Object id, LazyToOneState state) {
    Entry entry = new Entry(entity, metadata, id);
    entry.lazyToOne = state;
    entries.put(entity, entry);
    orderedEntries.add(entry);
    if (id != null) identityMap.put(new EntityKey(metadata.entityType(), id), entry);
    return entry;
  }

  Entry registerManaged(Object entity, EntityMetadata metadata, Object id) {
    Entry entry = entryByKey(metadata.entityType(), id);
    if (entry != null) return entry;
    entry = registerLoaded(entity, metadata, id);
    return entry;
  }

  void putIdentity(Entry entry) {
    if (entry.id != null)
      identityMap.put(new EntityKey(entry.metadata.entityType(), entry.id), entry);
  }

  void removeIdentity(Entry entry) {
    if (entry.id != null) identityMap.remove(new EntityKey(entry.metadata.entityType(), entry.id));
  }

  void detach(Entry entry) {
    entries.remove(entry.entity);
    orderedEntries.remove(entry);
    removeIdentity(entry);
    entry.detached = true;
    detached.add(entry.entity);
  }

  boolean isDetached(Object entity) {
    return detached.contains(entity);
  }

  Set<Object> detachedObjects() {
    return detached;
  }

  @SuppressWarnings("unchecked")
  <T> T findByIdentity(Class<T> type, Object id) {
    Entry entry = entryByKey(type, id);
    if (entry == null || entry.state == EntityState.REMOVED) return null;
    return (T) entry.entity;
  }

  void close() {
    for (Entry entry : java.util.List.copyOf(entries.values())) {
      entry.detached = true;
      detached.add(entry.entity);
    }
    entries.clear();
    orderedEntries.clear();
    identityMap.clear();
    active = false;
  }

  void removeEntry(Entry entry) {
    entries.remove(entry.entity);
    orderedEntries.remove(entry);
    removeIdentity(entry);
  }

  void clearEntries() {
    for (Entry entry : java.util.List.copyOf(entries.values())) {
      entry.detached = true;
      detached.add(entry.entity);
    }
    entries.clear();
    orderedEntries.clear();
    identityMap.clear();
  }

  java.util.Collection<Entry> managedEntries() {
    return new java.util.ArrayList<>(orderedEntries);
  }
}
