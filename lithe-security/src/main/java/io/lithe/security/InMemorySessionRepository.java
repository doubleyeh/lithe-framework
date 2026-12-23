package io.lithe.security;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Bounded in-memory session repository for single-node deployments and tests. */
public final class InMemorySessionRepository implements SessionRepository {

  public static final int DEFAULT_MAX_SESSIONS = 10_000;

  private final Map<String, Session> sessions = new ConcurrentHashMap<>();
  private final SecureRandom random = new SecureRandom();
  private final Clock clock;
  private final int maxSessions;

  public InMemorySessionRepository() {
    this(DEFAULT_MAX_SESSIONS, Clock.systemUTC());
  }

  public InMemorySessionRepository(int maxSessions, Clock clock) {
    if (maxSessions <= 0) {
      throw new IllegalArgumentException("maxSessions must be greater than 0");
    }
    this.maxSessions = maxSessions;
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public Session create(Duration ttl) {
    Objects.requireNonNull(ttl, "ttl");
    if (ttl.isZero() || ttl.isNegative()) {
      throw new IllegalArgumentException("ttl must be greater than 0");
    }
    Instant now = clock.instant();
    cleanupExpiredAt(now);
    if (sessions.size() >= maxSessions) {
      evictOldest();
    }
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    String id = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    Session session = new Session(id, now, now.plus(ttl));
    sessions.put(id, session);
    return session;
  }

  @Override
  public Optional<Session> find(String sessionId) {
    if (sessionId == null || sessionId.isBlank()) {
      return Optional.empty();
    }
    Instant now = clock.instant();
    Session session = sessions.get(sessionId);
    if (session == null) {
      return Optional.empty();
    }
    if (session.isInvalidated() || session.isExpired(now)) {
      sessions.remove(sessionId, session);
      return Optional.empty();
    }
    session.touch(now);
    return Optional.of(session);
  }

  @Override
  public void delete(String sessionId) {
    if (sessionId != null) {
      sessions.remove(sessionId);
    }
  }

  @Override
  public void cleanupExpired() {
    cleanupExpiredAt(clock.instant());
  }

  private void cleanupExpiredAt(Instant now) {
    List<String> expired = new ArrayList<>();
    for (Map.Entry<String, Session> entry : sessions.entrySet()) {
      Session session = entry.getValue();
      if (session.isInvalidated() || session.isExpired(now)) {
        expired.add(entry.getKey());
      }
    }
    for (String id : expired) {
      sessions.remove(id);
    }
  }

  private void evictOldest() {
    sessions.entrySet().stream()
        .min(Comparator.comparing(entry -> entry.getValue().lastAccessedAt()))
        .ifPresent(entry -> sessions.remove(entry.getKey(), entry.getValue()));
  }

  public int size() {
    return sessions.size();
  }
}
