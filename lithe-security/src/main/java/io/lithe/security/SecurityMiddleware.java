package io.lithe.security;

import io.lithe.common.HttpMethod;
import io.lithe.web.Middleware;
import io.lithe.web.Next;
import io.lithe.web.RequestContext;
import io.lithe.web.ResponseContext;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Security middleware providing security headers, CORS, CSRF and authentication/authorization. */
public final class SecurityMiddleware implements Middleware {

  private final SecurityConfig config;
  private final Authenticator authenticator;
  private final AuthorizationPolicy authorizationPolicy;

  private SecurityMiddleware(Builder builder) {
    this.config = builder.config;
    this.authenticator = builder.authenticator;
    this.authorizationPolicy = builder.authorizationPolicy;
  }

  public static Builder builder(SecurityConfig config) {
    return new Builder(config);
  }

  @Override
  public void apply(RequestContext request, ResponseContext response, Next next) throws Exception {
    try {
      if (config.securityHeaders()) {
        applySecurityHeaders(response);
      }
      if (handleCors(request, response)) {
        return;
      }
      if (config.csrfEnabled() && isUnsafe(request) && !hasValidCsrfToken(request)) {
        writeError(response, 403, "FORBIDDEN", "CSRF token missing or invalid");
        return;
      }
      SecurityContext context;
      try {
        context = authenticate(request);
      } catch (LitheSecurityException ex) {
        writeError(response, 401, "UNAUTHORIZED", "Authentication failed");
        return;
      }
      SecurityContextHolder.set(context);
      boolean allowed;
      try {
        allowed = authorizationPolicy == null || authorizationPolicy.isAllowed(context, request);
      } catch (LitheSecurityException ex) {
        writeError(response, 403, "FORBIDDEN", "Access denied");
        return;
      }
      if (!allowed) {
        if (context.isAuthenticated()) {
          writeError(response, 403, "FORBIDDEN", "Access denied");
        } else {
          writeError(response, 401, "UNAUTHORIZED", "Authentication required");
        }
        return;
      }
      next.run();
    } finally {
      SecurityContextHolder.clear();
    }
  }

  private SecurityContext authenticate(RequestContext request) throws Exception {
    if (authenticator == null) {
      return SecurityContext.anonymous();
    }
    Optional<Principal> principal = authenticator.authenticate(request);
    return principal.map(SecurityContext::authenticated).orElseGet(SecurityContext::anonymous);
  }

  private static void applySecurityHeaders(ResponseContext response) {
    response.header("X-Content-Type-Options", "nosniff");
    response.header("X-Frame-Options", "DENY");
    response.header("Referrer-Policy", "no-referrer");
  }

  private boolean handleCors(RequestContext request, ResponseContext response) {
    String origin = request.header("Origin");
    if (origin == null || origin.isBlank()) {
      return false;
    }
    boolean preflight =
        request.method() == HttpMethod.OPTIONS
            && request.header("Access-Control-Request-Method") != null;
    boolean allowed =
        config.corsAllowedOrigins().contains("*") || config.corsAllowedOrigins().contains(origin);
    if (!allowed) {
      if (preflight) {
        writeError(response, 403, "FORBIDDEN", "CORS origin not allowed");
        return true;
      }
      return false;
    }
    if (config.corsAllowCredentials()) {
      response.header("Access-Control-Allow-Origin", origin);
      response.header("Access-Control-Allow-Credentials", "true");
    } else if (config.corsAllowedOrigins().contains("*")) {
      response.header("Access-Control-Allow-Origin", "*");
    } else {
      response.header("Access-Control-Allow-Origin", origin);
    }
    response.header("Vary", "Origin");
    if (preflight) {
      response.header(
          "Access-Control-Allow-Methods", String.join(", ", config.corsAllowedMethods()));
      String requestedHeaders = request.header("Access-Control-Request-Headers");
      if (config.corsAllowedHeaders().contains("*")) {
        response.header(
            "Access-Control-Allow-Headers",
            requestedHeaders == null || requestedHeaders.isBlank() ? "*" : requestedHeaders);
      } else {
        response.header(
            "Access-Control-Allow-Headers", String.join(", ", config.corsAllowedHeaders()));
      }
      response.status(204);
      response.bytes(new byte[0]);
      return true;
    }
    return false;
  }

  private static boolean isUnsafe(RequestContext request) {
    return switch (request.method()) {
      case GET, HEAD, OPTIONS -> false;
      default -> true;
    };
  }

  private boolean hasValidCsrfToken(RequestContext request) {
    String headerToken = request.header(config.csrfHeaderName());
    String cookieToken = cookieValue(request.header("Cookie"), config.csrfCookieName());
    if (headerToken == null
        || headerToken.isBlank()
        || cookieToken == null
        || cookieToken.isBlank()) {
      return false;
    }
    return MessageDigest.isEqual(
        headerToken.getBytes(StandardCharsets.UTF_8), cookieToken.getBytes(StandardCharsets.UTF_8));
  }

  private static String cookieValue(String cookieHeader, String cookieName) {
    if (cookieHeader == null || cookieHeader.isBlank()) {
      return null;
    }
    for (String part : cookieHeader.split(";")) {
      String trimmed = part.trim();
      int eq = trimmed.indexOf('=');
      if (eq <= 0) {
        continue;
      }
      if (trimmed.substring(0, eq).trim().equals(cookieName)) {
        return trimmed.substring(eq + 1).trim();
      }
    }
    return null;
  }

  private static void writeError(
      ResponseContext response, int status, String code, String message) {
    if (response.isCommitted()) {
      response.abort();
      return;
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("status", status);
    body.put("code", code);
    body.put("message", message);
    response.json(status, body);
  }

  /** Builder for {@link SecurityMiddleware}. */
  public static final class Builder {
    private final SecurityConfig config;
    private Authenticator authenticator;
    private AuthorizationPolicy authorizationPolicy;

    private Builder(SecurityConfig config) {
      this.config = Objects.requireNonNull(config, "config");
    }

    public Builder authenticator(Authenticator authenticator) {
      this.authenticator = Objects.requireNonNull(authenticator, "authenticator");
      return this;
    }

    public Builder authorization(AuthorizationPolicy authorizationPolicy) {
      this.authorizationPolicy = Objects.requireNonNull(authorizationPolicy, "authorizationPolicy");
      return this;
    }

    public SecurityMiddleware build() {
      return new SecurityMiddleware(this);
    }
  }
}
