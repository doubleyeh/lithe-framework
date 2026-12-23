package io.lithe.security;

import io.lithe.json.JsonCodec;
import io.lithe.json.LitheJsonException;
import io.lithe.json.TypeRef;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** HS256 JWT service using JDK HMAC-SHA256 and the LITHE JSON SPI. */
public final class HmacJwtService implements JwtService {

  private static final Base64.Encoder BASE64_URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
  private static final Base64.Decoder BASE64_URL_DECODER = Base64.getUrlDecoder();
  private static final String HEADER_JSON = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";

  private final JwtConfig config;
  private final JsonCodec codec;
  private final Clock clock;

  public HmacJwtService(JwtConfig config, JsonCodec codec) {
    this(config, codec, Clock.systemUTC());
  }

  public HmacJwtService(JwtConfig config, JsonCodec codec, Clock clock) {
    this.config = Objects.requireNonNull(config, "config");
    this.codec = Objects.requireNonNull(codec, "codec");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public String issue(String subject, Map<String, Object> claims) {
    Objects.requireNonNull(subject, "subject");
    Objects.requireNonNull(claims, "claims");
    if (subject.isBlank()) {
      throw new IllegalArgumentException("subject must not be blank");
    }
    Instant now = clock.instant();
    Instant expires = now.plus(config.defaultTtl());
    Map<String, Object> payload = new LinkedHashMap<>();
    for (Map.Entry<String, Object> entry : claims.entrySet()) {
      String key = Objects.requireNonNull(entry.getKey(), "claim key");
      if (key.equals("iss") || key.equals("sub") || key.equals("iat") || key.equals("exp")) {
        throw new LitheSecurityException(
            LitheSecurityException.Reason.INVALID_CONFIGURATION, "reserved claim key: " + key);
      }
      payload.put(key, entry.getValue());
    }
    payload.put("iss", config.issuer());
    payload.put("sub", subject);
    payload.put("iat", now.getEpochSecond());
    payload.put("exp", expires.getEpochSecond());
    String headerPart = encode(HEADER_JSON.getBytes(StandardCharsets.UTF_8));
    String payloadPart;
    try {
      payloadPart = encode(codec.encode(payload));
    } catch (LitheJsonException ex) {
      throw new LitheSecurityException(
          LitheSecurityException.Reason.INVALID_CONFIGURATION, "failed to encode JWT payload", ex);
    }
    String signingInput = headerPart + "." + payloadPart;
    String signaturePart = encode(sign(signingInput));
    return signingInput + "." + signaturePart;
  }

  @Override
  public JwtClaims verify(String token) {
    if (token == null || token.isBlank()) {
      throw invalidToken("JWT token is missing");
    }
    String[] parts = token.split("\\.", -1);
    if (parts.length != 3 || parts[0].isEmpty() || parts[1].isEmpty() || parts[2].isEmpty()) {
      throw invalidToken("JWT token format is invalid");
    }
    byte[] providedSignature;
    try {
      providedSignature = BASE64_URL_DECODER.decode(parts[2]);
    } catch (IllegalArgumentException ex) {
      throw invalidToken("JWT signature encoding is invalid");
    }
    String signingInput = parts[0] + "." + parts[1];
    byte[] expectedSignature = sign(signingInput);
    if (!MessageDigest.isEqual(expectedSignature, providedSignature)) {
      throw new LitheSecurityException(
          LitheSecurityException.Reason.INVALID_SIGNATURE, "JWT signature is invalid");
    }
    try {
      byte[] headerBytes = BASE64_URL_DECODER.decode(parts[0]);
      Map<String, Object> header = decodeMap(headerBytes);
      if (!"HS256".equals(header.get("alg")) || !"JWT".equals(header.get("typ"))) {
        throw invalidToken("JWT header is unsupported");
      }
      byte[] payloadBytes = BASE64_URL_DECODER.decode(parts[1]);
      Map<String, Object> payload = decodeMap(payloadBytes);
      String issuer = stringClaim(payload, "iss");
      if (!config.issuer().equals(issuer)) {
        throw invalidToken("JWT issuer is invalid");
      }
      String subject = stringClaim(payload, "sub");
      long issuedAt = longClaim(payload, "iat");
      long expiresAt = longClaim(payload, "exp");
      Instant now = clock.instant();
      if (expiresAt <= now.getEpochSecond()) {
        throw new LitheSecurityException(
            LitheSecurityException.Reason.TOKEN_EXPIRED, "JWT token has expired");
      }
      Map<String, Object> extra = new LinkedHashMap<>();
      for (Map.Entry<String, Object> entry : payload.entrySet()) {
        String key = entry.getKey();
        if (!key.equals("iss") && !key.equals("sub") && !key.equals("iat") && !key.equals("exp")) {
          extra.put(key, entry.getValue());
        }
      }
      return new JwtClaims(
          subject,
          issuer,
          Instant.ofEpochSecond(issuedAt),
          Instant.ofEpochSecond(expiresAt),
          extra);
    } catch (LitheSecurityException ex) {
      throw ex;
    } catch (IllegalArgumentException | LitheJsonException ex) {
      throw invalidToken("JWT token is invalid");
    }
  }

  private Map<String, Object> decodeMap(byte[] json) {
    try {
      Map<String, Object> result = codec.decode(json, new TypeRef<Map<String, Object>>() {});
      if (result == null) {
        throw invalidToken("JWT JSON payload is missing");
      }
      return result;
    } catch (LitheJsonException ex) {
      throw invalidToken("JWT JSON payload is invalid");
    }
  }

  private static String stringClaim(Map<String, Object> payload, String name) {
    Object value = payload.get(name);
    if (!(value instanceof String text) || text.isBlank()) {
      throw invalidToken("JWT claim '" + name + "' is missing or invalid");
    }
    return text;
  }

  private static long longClaim(Map<String, Object> payload, String name) {
    Object value = payload.get(name);
    if (!(value instanceof Number number)) {
      throw invalidToken("JWT claim '" + name + "' is missing or invalid");
    }
    return number.longValue();
  }

  private byte[] sign(String signingInput) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(config.secretBytes(), "HmacSHA256"));
      return mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8));
    } catch (GeneralSecurityException ex) {
      throw new LitheSecurityException(
          LitheSecurityException.Reason.INVALID_CONFIGURATION, "HMAC-SHA256 is not available", ex);
    }
  }

  private static String encode(byte[] bytes) {
    return BASE64_URL_ENCODER.encodeToString(bytes);
  }

  private static LitheSecurityException invalidToken(String message) {
    return new LitheSecurityException(LitheSecurityException.Reason.INVALID_TOKEN, message);
  }
}
