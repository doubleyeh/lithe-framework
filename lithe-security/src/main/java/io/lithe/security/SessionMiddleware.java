package io.lithe.security;

import io.lithe.common.HttpMethod;
import io.lithe.web.Middleware;
import io.lithe.web.Next;
import io.lithe.web.RequestContext;
import io.lithe.web.ResponseContext;
import java.time.Duration;
import java.util.Objects;

/**
 * Session middleware loading/creating a session from a cookie and clearing context after request.
 */
public final class SessionMiddleware implements Middleware {

  private final SessionRepository repository;
  private final Duration ttl;
  private final String cookieName;
  private final boolean secureCookie;

  private SessionMiddleware(Builder builder) {
    this.repository = builder.repository;
    this.ttl = builder.ttl;
    this.cookieName = builder.cookieName;
    this.secureCookie = builder.secureCookie;
  }

  public static Builder builder(SessionRepository repository) {
    return new Builder(repository);
  }

  @Override
  public void apply(RequestContext request, ResponseContext response, Next next) throws Exception {
    String sessionId = cookieValue(request.header("Cookie"), cookieName);
    Session session = sessionId == null ? null : repository.find(sessionId).orElse(null);
    boolean created = false;
    if (session == null) {
      session = repository.create(ttl);
      created = true;
    }
    SessionContextHolder.set(session);
    if (created && request.method() != HttpMethod.OPTIONS) {
      String cookie =
          cookieName
              + "="
              + session.id()
              + "; Path=/; HttpOnly; SameSite=Lax"
              + (secureCookie ? "; Secure" : "");
      response.header("Set-Cookie", cookie);
    }
    try {
      next.run();
    } finally {
      if (session.isInvalidated()) {
        repository.delete(session.id());
      }
      SessionContextHolder.clear();
    }
  }

  private static String cookieValue(String cookieHeader, String cookieName) {
    if (cookieHeader == null || cookieHeader.isBlank()) {
      return null;
    }
    for (String part : cookieHeader.split(";")) {
      String trimmed = part.trim();
      int eq = trimmed.indexOf('=');
      if (eq > 0 && trimmed.substring(0, eq).trim().equals(cookieName)) {
        String value = trimmed.substring(eq + 1).trim();
        return value.isEmpty() ? null : value;
      }
    }
    return null;
  }

  /** Builder for {@link SessionMiddleware}. */
  public static final class Builder {
    private final SessionRepository repository;
    private Duration ttl = Duration.ofMinutes(30);
    private String cookieName = "LITHE_SESSION";
    private boolean secureCookie;

    private Builder(SessionRepository repository) {
      this.repository = Objects.requireNonNull(repository, "repository");
    }

    public Builder ttl(Duration ttl) {
      this.ttl = Objects.requireNonNull(ttl, "ttl");
      return this;
    }

    public Builder cookieName(String cookieName) {
      this.cookieName = Objects.requireNonNull(cookieName, "cookieName");
      return this;
    }

    public Builder secureCookie(boolean secureCookie) {
      this.secureCookie = secureCookie;
      return this;
    }

    public SessionMiddleware build() {
      if (ttl.isZero() || ttl.isNegative()) {
        throw new IllegalArgumentException("ttl must be greater than 0");
      }
      if (cookieName.isBlank()) {
        throw new IllegalArgumentException("cookieName must not be blank");
      }
      return new SessionMiddleware(this);
    }
  }
}
