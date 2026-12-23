package io.lithe.security;

import java.util.Optional;

/** Thread-local current session holder; SessionMiddleware always clears in finally. */
public final class SessionContextHolder {

  private static final ThreadLocal<Session> CURRENT = new ThreadLocal<>();

  private SessionContextHolder() {}

  public static Optional<Session> current() {
    return Optional.ofNullable(CURRENT.get());
  }

  static void set(Session session) {
    CURRENT.set(session);
  }

  static void clear() {
    CURRENT.remove();
  }
}
