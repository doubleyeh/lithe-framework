package io.lithe.data.orm.cache;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Optional;

/** Bounded in-process second-level cache with optional TTL and LRU eviction. */
public final class SimpleSecondLevelCache implements SecondLevelCache {

  private final int maxEntries;
  private final Duration ttl;
  private final Clock clock;
  private final LinkedHashMap<Key, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);

  public SimpleSecondLevelCache(int maxEntries, Duration ttl) {
    this(maxEntries, ttl, Clock.systemUTC());
  }

  public SimpleSecondLevelCache(int maxEntries, Duration ttl, Clock clock) {
    if (maxEntries <= 0) throw new IllegalArgumentException("maxEntries must be greater than zero");
    if (ttl == null || ttl.isZero() || ttl.isNegative())
      throw new IllegalArgumentException("ttl must be greater than zero");
    this.maxEntries = maxEntries;
    this.ttl = ttl;
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public synchronized Optional<Object> get(Class<?> entityType, Object id) {
    Entry entry = entries.get(new Key(entityType, id));
    if (entry == null) return Optional.empty();
    if (clock.instant().isAfter(entry.expiresAt)) {
      entries.remove(new Key(entityType, id));
      return Optional.empty();
    }
    return Optional.of(entry.value);
  }

  @Override
  public synchronized void put(Class<?> entityType, Object id, Object detachedEntity) {
    Key key = new Key(entityType, id);
    entries.remove(key);
    entries.put(key, new Entry(detachedEntity, clock.instant().plus(ttl)));
    evictIfNeeded();
  }

  @Override
  public synchronized void evict(Class<?> entityType, Object id) {
    entries.remove(new Key(entityType, id));
  }

  @Override
  public synchronized void evict(Class<?> entityType) {
    entries.keySet().removeIf(key -> key.type.equals(entityType));
  }

  @Override
  public synchronized void clear() {
    entries.clear();
  }

  public synchronized int size() {
    return entries.size();
  }

  private void evictIfNeeded() {
    while (entries.size() > maxEntries) {
      Iterator<Key> it = entries.keySet().iterator();
      if (!it.hasNext()) break;
      it.next();
      it.remove();
    }
  }

  private record Key(Class<?> type, Object id) {}

  private record Entry(Object value, Instant expiresAt) {}
}
