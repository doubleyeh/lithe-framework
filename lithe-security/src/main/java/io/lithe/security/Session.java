package io.lithe.security;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Mutable per-session state with thread-safe attributes. */
public final class Session {

  private final String id;
  private final Instant createdAt;
  private final Instant expiresAt;
  private final Map<String, Object> attributes = new ConcurrentHashMap<>();
  private final AtomicBoolean invalidated = new AtomicBoolean();
  private volatile Instant lastAccessedAt;

  public Session(String id, Instant createdAt, Instant expiresAt) {
    this.id = Objects.requireNonNull(id, "id");
    this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
    this.lastAccessedAt = createdAt;
  }

  public String id() {
    return id;
  }

  public Instant createdAt() {
    return createdAt;
  }

  public Instant expiresAt() {
    return expiresAt;
  }

  public Instant lastAccessedAt() {
    return lastAccessedAt;
  }

  public boolean isExpired(Instant now) {
    return !now.isBefore(expiresAt);
  }

  public boolean isInvalidated() {
    return invalidated.get();
  }

  public void invalidate() {
    invalidated.set(true);
  }

  void touch(Instant now) {
    lastAccessedAt = now;
  }

  public void setAttribute(String name, Object value) {
    attributes.put(Objects.requireNonNull(name, "name"), Objects.requireNonNull(value, "value"));
  }

  public Optional<Object> getAttribute(String name) {
    return Optional.ofNullable(attributes.get(Objects.requireNonNull(name, "name")));
  }

  public void removeAttribute(String name) {
    attributes.remove(Objects.requireNonNull(name, "name"));
  }

  public Set<String> attributeNames() {
    return Set.copyOf(attributes.keySet());
  }

  Map<String, Object> snapshotAttributes() {
    return Collections.unmodifiableMap(new java.util.LinkedHashMap<>(attributes));
  }
}
