package io.lithe.security;

import java.time.Duration;
import java.util.Optional;

/** Session storage SPI. */
public interface SessionRepository {

  Session create(Duration ttl);

  /** Finds a live session, touching last access; expired sessions are removed. */
  Optional<Session> find(String sessionId);

  void delete(String sessionId);

  void cleanupExpired();
}
