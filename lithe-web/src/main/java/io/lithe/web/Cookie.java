package io.lithe.web;

import java.time.Duration;
import java.util.Objects;

/** Immutable HTTP cookie value used to parse requests and build Set-Cookie headers. */
public final class Cookie {

  public enum SameSite {
    STRICT("Strict"),
    LAX("Lax"),
    NONE("None");

    private final String headerValue;

    SameSite(String headerValue) {
      this.headerValue = headerValue;
    }

    public String headerValue() {
      return headerValue;
    }
  }

  private final String name;
  private final String value;
  private final String path;
  private final String domain;
  private final Duration maxAge;
  private final boolean secure;
  private final boolean httpOnly;
  private final SameSite sameSite;

  private Cookie(Builder builder) {
    this.name = builder.name;
    this.value = builder.value;
    this.path = builder.path;
    this.domain = builder.domain;
    this.maxAge = builder.maxAge;
    this.secure = builder.secure;
    this.httpOnly = builder.httpOnly;
    this.sameSite = builder.sameSite;
  }

  public static Builder builder(String name, String value) {
    return new Builder(name, value);
  }

  public String name() {
    return name;
  }

  public String value() {
    return value;
  }

  public String path() {
    return path;
  }

  public String domain() {
    return domain;
  }

  public Duration maxAge() {
    return maxAge;
  }

  public boolean secure() {
    return secure;
  }

  public boolean httpOnly() {
    return httpOnly;
  }

  public SameSite sameSite() {
    return sameSite;
  }

  /** Serializes this cookie as a Set-Cookie header value without the header name. */
  public String toHeaderValue() {
    StringBuilder out = new StringBuilder();
    out.append(name).append('=').append(value);
    if (path != null) {
      out.append("; Path=").append(path);
    }
    if (domain != null) {
      out.append("; Domain=").append(domain);
    }
    if (maxAge != null) {
      out.append("; Max-Age=").append(maxAge.toSeconds());
    }
    if (secure) {
      out.append("; Secure");
    }
    if (httpOnly) {
      out.append("; HttpOnly");
    }
    out.append("; SameSite=").append(sameSite.headerValue());
    return out.toString();
  }

  /** Builder for {@link Cookie}. */
  public static final class Builder {
    private final String name;
    private final String value;
    private String path = "/";
    private String domain;
    private Duration maxAge;
    private boolean secure;
    private boolean httpOnly = true;
    private SameSite sameSite = SameSite.LAX;

    private Builder(String name, String value) {
      this.name = validateName(name);
      this.value = validateValue(value);
    }

    public Builder path(String path) {
      if (path == null) {
        this.path = null;
        return this;
      }
      validateAttribute("path", path);
      this.path = path;
      return this;
    }

    public Builder domain(String domain) {
      if (domain == null) {
        this.domain = null;
        return this;
      }
      validateAttribute("domain", domain);
      if (domain.isEmpty()) {
        throw new IllegalArgumentException("cookie domain must not be empty");
      }
      this.domain = domain;
      return this;
    }

    public Builder maxAge(Duration maxAge) {
      Objects.requireNonNull(maxAge, "maxAge");
      if (maxAge.isNegative()) {
        throw new IllegalArgumentException("cookie maxAge must not be negative");
      }
      this.maxAge = maxAge;
      return this;
    }

    public Builder secure(boolean secure) {
      this.secure = secure;
      return this;
    }

    public Builder httpOnly(boolean httpOnly) {
      this.httpOnly = httpOnly;
      return this;
    }

    public Builder sameSite(SameSite sameSite) {
      this.sameSite = Objects.requireNonNull(sameSite, "sameSite");
      return this;
    }

    public Cookie build() {
      if (sameSite == SameSite.NONE && !secure) {
        throw new IllegalArgumentException("SameSite=None requires Secure");
      }
      return new Cookie(this);
    }
  }

  private static String validateName(String name) {
    Objects.requireNonNull(name, "name");
    if (name.isEmpty()) {
      throw new IllegalArgumentException("cookie name must not be empty");
    }
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (!isTokenChar(c)) {
        throw new IllegalArgumentException("invalid cookie name: " + name);
      }
    }
    return name;
  }

  private static String validateValue(String value) {
    Objects.requireNonNull(value, "value");
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c <= 0x20 || c >= 0x7f || c == ';' || c == ',' || c == '"') {
        throw new IllegalArgumentException("invalid cookie value");
      }
    }
    return value;
  }

  private static void validateAttribute(String label, String value) {
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c < 0x20 || c == 0x7f || c == ';') {
        throw new IllegalArgumentException("invalid cookie " + label);
      }
    }
  }

  private static boolean isTokenChar(char c) {
    if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
      return true;
    }
    return "!#$%&'*+-.^_`|~".indexOf(c) >= 0;
  }
}
