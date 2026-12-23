package io.lithe.data.orm;

import io.lithe.data.LazyInitializationException;
import io.lithe.data.orm.metadata.EntityMetadata;
import java.util.Objects;

/** Shared state between a lazy to-one proxy and its PersistenceContext entry. */
public final class LazyToOneState {

  final SimpleEntityManager manager;
  final PersistenceContext.Entry entry;
  final boolean inverse;
  volatile boolean initialized;
  boolean initializing;
  Object inverseOwnerId;
  EntityMetadata.RelationInfo inverseRelation;

  LazyToOneState(SimpleEntityManager manager, PersistenceContext.Entry entry) {
    this(manager, entry, false, null, null);
  }

  LazyToOneState(
      SimpleEntityManager manager,
      PersistenceContext.Entry entry,
      boolean inverse,
      Object inverseOwnerId,
      EntityMetadata.RelationInfo inverseRelation) {
    this.manager = Objects.requireNonNull(manager, "manager");
    this.entry = Objects.requireNonNull(entry, "entry");
    this.inverse = inverse;
    this.inverseOwnerId = inverseOwnerId;
    this.inverseRelation = inverseRelation;
  }

  public void ensureInitialized() {
    if (initialized) return;
    PersistenceContext context = manager.persistenceContext();
    if (!context.isActive() || entry.detached || context.entryOf(entry.entity) != entry) {
      throw new LazyInitializationException(
          "lazy to-one relation accessed outside active PersistenceContext for "
              + entry.metadata.entityType().getSimpleName());
    }
    if (initializing) return;
    initializing = true;
    try {
      manager.initializeLazyToOne(this);
      initialized = true;
    } finally {
      initializing = false;
    }
  }

  public boolean isInitialized() {
    return initialized;
  }

  public Object targetId() {
    return entry.id;
  }
}
