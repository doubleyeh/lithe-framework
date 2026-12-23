package io.lithe.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;

/** Immutable configuration for HMAC JWT signing and verification. */
public final class JwtConfig {

  public static final int MIN_SECRET_BYTES = 32;

  private final byte[] secret;
  private final String issuer;
  private final Duration defaultTtl;

  private JwtConfig(Builder builder) {
    byte[] bytes = builder.secret.getBytes(StandardCharsets.UTF_8);
    if (bytes.length < MIN_SECRET_BYTES) {
      throw new IllegalArgumentException("JWT secret must be at least 32 UTF-8 bytes");
    }
    if (builder.issuer.isBlank()) {
      throw new IllegalArgumentException("issuer must not be blank");
    }
    if (builder.defaultTtl.isZero() || builder.defaultTtl.isNegative()) {
      throw new IllegalArgumentException("defaultTtl must be greater than 0");
    }
    this.secret = bytes;
    this.issuer = builder.issuer;
    this.defaultTtl = builder.defaultTtl;
  }

  public static Builder builder() {
    return new Builder();
  }

  public String issuer() {
    return issuer;
  }

  public Duration defaultTtl() {
    return defaultTtl;
  }

  byte[] secretBytes() {
    return secret.clone();
  }

  public static final class Builder {
    private String secret;
    private String issuer = "lithe";
    private Duration defaultTtl = Duration.ofHours(1);

    private Builder() {}

    public Builder secret(String secret) {
      this.secret = Objects.requireNonNull(secret, "secret");
      return this;
    }

    public Builder issuer(String issuer) {
      this.issuer = Objects.requireNonNull(issuer, "issuer");
      return this;
    }

    public Builder defaultTtl(Duration defaultTtl) {
      this.defaultTtl = Objects.requireNonNull(defaultTtl, "defaultTtl");
      return this;
    }

    public JwtConfig build() {
      if (secret == null) {
        throw new IllegalArgumentException("secret is required");
      }
      return new JwtConfig(this);
    }
  }
}
