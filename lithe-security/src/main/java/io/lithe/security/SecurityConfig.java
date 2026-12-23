package io.lithe.security;

import io.lithe.config.ConfigObject;
import io.lithe.config.ConfigProperty;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Immutable security configuration bindable from configuration records. */
@ConfigObject(prefix = "lithe.security")
public record SecurityConfig(
    @ConfigProperty(defaultValue = "true") boolean securityHeaders,
    @ConfigProperty(defaultValue = "") List<String> corsAllowedOrigins,
    @ConfigProperty(defaultValue = "GET,POST,PUT,PATCH,DELETE,OPTIONS,HEAD")
        List<String> corsAllowedMethods,
    @ConfigProperty(defaultValue = "*") List<String> corsAllowedHeaders,
    @ConfigProperty(defaultValue = "false") boolean corsAllowCredentials,
    @ConfigProperty(defaultValue = "false") boolean csrfEnabled,
    @ConfigProperty(defaultValue = "X-CSRF-Token") String csrfHeaderName,
    @ConfigProperty(defaultValue = "XSRF-TOKEN") String csrfCookieName) {

  public SecurityConfig {
    corsAllowedOrigins = normalizeOrigins(corsAllowedOrigins);
    corsAllowedMethods = normalizeMethods(corsAllowedMethods);
    corsAllowedHeaders = normalizeHeaders(corsAllowedHeaders);
    csrfHeaderName = requireNonBlank(csrfHeaderName, "csrfHeaderName");
    csrfCookieName = requireNonBlank(csrfCookieName, "csrfCookieName");
    if (corsAllowCredentials && corsAllowedOrigins.contains("*")) {
      throw new IllegalArgumentException(
          "corsAllowCredentials cannot be used with wildcard origin '*'");
    }
  }

  public static SecurityConfig defaults() {
    return builder().build();
  }

  public static Builder builder() {
    return new Builder();
  }

  private static List<String> normalizeOrigins(List<String> values) {
    Objects.requireNonNull(values, "corsAllowedOrigins");
    List<String> result = new ArrayList<>();
    for (String value : values) {
      if (value == null) {
        throw new IllegalArgumentException("cors origin must not be null");
      }
      String trimmed = value.trim();
      if (trimmed.isEmpty()) {
        continue;
      }
      if (!trimmed.equals("*")
          && !trimmed.startsWith("http://")
          && !trimmed.startsWith("https://")) {
        throw new IllegalArgumentException("invalid CORS origin: " + trimmed);
      }
      result.add(trimmed);
    }
    return List.copyOf(result);
  }

  private static List<String> normalizeMethods(List<String> values) {
    Objects.requireNonNull(values, "corsAllowedMethods");
    List<String> result = new ArrayList<>();
    for (String value : values) {
      if (value == null || value.isBlank()) {
        continue;
      }
      result.add(value.trim().toUpperCase(Locale.ROOT));
    }
    return List.copyOf(result);
  }

  private static List<String> normalizeHeaders(List<String> values) {
    Objects.requireNonNull(values, "corsAllowedHeaders");
    List<String> result = new ArrayList<>();
    for (String value : values) {
      if (value == null || value.isBlank()) {
        continue;
      }
      result.add(value.trim());
    }
    return result.isEmpty() ? List.of("*") : List.copyOf(result);
  }

  private static String requireNonBlank(String value, String field) {
    Objects.requireNonNull(value, field);
    if (value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
    return value;
  }

  /** Builder using the same defaults as configuration binding. */
  public static final class Builder {
    private boolean securityHeaders = true;
    private List<String> corsAllowedOrigins = List.of();
    private List<String> corsAllowedMethods =
        List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD");
    private List<String> corsAllowedHeaders = List.of("*");
    private boolean corsAllowCredentials;
    private boolean csrfEnabled;
    private String csrfHeaderName = "X-CSRF-Token";
    private String csrfCookieName = "XSRF-TOKEN";

    private Builder() {}

    public Builder securityHeaders(boolean enabled) {
      this.securityHeaders = enabled;
      return this;
    }

    public Builder corsAllowedOrigins(String... origins) {
      this.corsAllowedOrigins = List.of(origins);
      return this;
    }

    public Builder corsAllowedOrigins(List<String> origins) {
      this.corsAllowedOrigins = List.copyOf(origins);
      return this;
    }

    public Builder corsAllowedMethods(List<String> methods) {
      this.corsAllowedMethods = List.copyOf(methods);
      return this;
    }

    public Builder corsAllowedHeaders(List<String> headers) {
      this.corsAllowedHeaders = List.copyOf(headers);
      return this;
    }

    public Builder corsAllowCredentials(boolean allowCredentials) {
      this.corsAllowCredentials = allowCredentials;
      return this;
    }

    public Builder csrfEnabled(boolean enabled) {
      this.csrfEnabled = enabled;
      return this;
    }

    public Builder csrfHeaderName(String headerName) {
      this.csrfHeaderName = headerName;
      return this;
    }

    public Builder csrfCookieName(String cookieName) {
      this.csrfCookieName = cookieName;
      return this;
    }

    public SecurityConfig build() {
      return new SecurityConfig(
          securityHeaders,
          corsAllowedOrigins,
          corsAllowedMethods,
          corsAllowedHeaders,
          corsAllowCredentials,
          csrfEnabled,
          csrfHeaderName,
          csrfCookieName);
    }
  }
}
