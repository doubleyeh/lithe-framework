package io.lithe.security;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable verified JWT claims. */
public final class JwtClaims {

  private final String subject;
  private final String issuer;
  private final Instant issuedAt;
  private final Instant expiresAt;
  private final Map<String, Object> claims;

  public JwtClaims(
      String subject,
      String issuer,
      Instant issuedAt,
      Instant expiresAt,
      Map<String, Object> claims) {
    this.subject = Objects.requireNonNull(subject, "subject");
    if (subject.isBlank()) {
      throw new IllegalArgumentException("subject must not be blank");
    }
    this.issuer = Objects.requireNonNull(issuer, "issuer");
    this.issuedAt = Objects.requireNonNull(issuedAt, "issuedAt");
    this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
    this.claims =
        Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(claims, "claims")));
  }

  public String subject() {
    return subject;
  }

  public String issuer() {
    return issuer;
  }

  public Instant issuedAt() {
    return issuedAt;
  }

  public Instant expiresAt() {
    return expiresAt;
  }

  public Map<String, Object> claims() {
    return claims;
  }

  public List<String> authorities() {
    Object value = claims.get("authorities");
    if (!(value instanceof List<?> list)) {
      return List.of();
    }
    List<String> result = new ArrayList<>();
    for (Object item : list) {
      if (item != null) {
        result.add(String.valueOf(item));
      }
    }
    return List.copyOf(result);
  }
}
