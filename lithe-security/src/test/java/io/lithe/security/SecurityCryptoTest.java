package io.lithe.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.lithe.json.JsonConfig;
import io.lithe.json.jackson.JacksonJsonCodec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SecurityCryptoTest {

  @Test
  void passwordEncoderUsesSaltedHashesAndConstantTimeMatching() {
    Pbkdf2PasswordEncoder encoder = new Pbkdf2PasswordEncoder(10_000);
    String first = encoder.encode("s3cret-pass");
    String second = encoder.encode("s3cret-pass");
    assertTrue(first.startsWith("pbkdf2_sha256$10000$"));
    assertFalse(first.equals(second));
    assertTrue(encoder.matches("s3cret-pass", first));
    assertTrue(encoder.matches("s3cret-pass", second));
    assertFalse(encoder.matches("wrong", first));
    assertFalse(encoder.matches("s3cret-pass", "invalid"));
    assertFalse(encoder.matches("s3cret-pass", null));
    assertThrows(IllegalArgumentException.class, () -> new Pbkdf2PasswordEncoder(100));
    assertThrows(IllegalArgumentException.class, () -> encoder.encode(""));
  }

  @Test
  void bcryptEncoderHashesAndVerifiesPasswords() {
    BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    assertEquals(4, encoder.cost());
    String first = encoder.encode("s3cret-pass");
    String second = encoder.encode("s3cret-pass");
    assertTrue(first.startsWith("$2a$04$"), first);
    assertFalse(first.equals(second));
    assertTrue(encoder.matches("s3cret-pass", first));
    assertTrue(encoder.matches("s3cret-pass", second));
    assertFalse(encoder.matches("wrong", first));
    assertFalse(encoder.matches("s3cret-pass", "invalid"));
    assertFalse(encoder.matches("s3cret-pass", null));
    assertFalse(encoder.matches(null, first));
    assertFalse(encoder.matches("", first));
    assertThrows(NullPointerException.class, () -> encoder.encode(null));
    assertThrows(IllegalArgumentException.class, () -> encoder.encode(""));
    assertThrows(IllegalArgumentException.class, () -> new BCryptPasswordEncoder(3));
    assertThrows(IllegalArgumentException.class, () -> new BCryptPasswordEncoder(32));
    assertEquals(10, new BCryptPasswordEncoder().cost());
  }

  @Test
  void jwtIssuesAndVerifiesTokensWithExpirySignatureAndClaims() {
    Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    JwtConfig config =
        JwtConfig.builder()
            .secret("0123456789abcdef0123456789abcdef")
            .issuer("lithe-test")
            .defaultTtl(Duration.ofMinutes(5))
            .build();
    JwtService service =
        new HmacJwtService(config, new JacksonJsonCodec(JsonConfig.builder().build()), clock);
    String token =
        service.issue("alice", Map.of("authorities", List.of("ROLE_USER"), "tenant", "t1"));
    JwtClaims claims = service.verify(token);
    assertEquals("alice", claims.subject());
    assertEquals("lithe-test", claims.issuer());
    assertEquals(Instant.parse("2026-01-01T00:00:00Z"), claims.issuedAt());
    assertEquals(Instant.parse("2026-01-01T00:05:00Z"), claims.expiresAt());
    assertEquals("t1", claims.claims().get("tenant"));
    assertTrue(claims.authorities().contains("ROLE_USER"));

    JwtService wrongSecret =
        new HmacJwtService(
            JwtConfig.builder()
                .secret("fedcba9876543210fedcba9876543210")
                .issuer("lithe-test")
                .build(),
            new JacksonJsonCodec(JsonConfig.builder().build()),
            clock);
    LitheSecurityException signature =
        assertThrows(LitheSecurityException.class, () -> wrongSecret.verify(token));
    assertEquals(LitheSecurityException.Reason.INVALID_SIGNATURE, signature.reason());

    CloudClock afterExpiry = new CloudClock(clock);
    afterExpiry.advance(Duration.ofMinutes(6));
    JwtService expiredService =
        new HmacJwtService(config, new JacksonJsonCodec(JsonConfig.builder().build()), afterExpiry);
    LitheSecurityException expired =
        assertThrows(LitheSecurityException.class, () -> expiredService.verify(token));
    assertEquals(LitheSecurityException.Reason.TOKEN_EXPIRED, expired.reason());

    assertThrows(LitheSecurityException.class, () -> service.verify("not-a-token"));
    String[] parts = token.split("\\.");
    String tampered = parts[0] + ".AAAA." + parts[2];
    LitheSecurityException tamperedError =
        assertThrows(LitheSecurityException.class, () -> service.verify(tampered));
    assertEquals(LitheSecurityException.Reason.INVALID_SIGNATURE, tamperedError.reason());

    assertThrows(IllegalArgumentException.class, () -> JwtConfig.builder().secret("short").build());
    assertThrows(
        LitheSecurityException.class, () -> service.issue("alice", Map.of("sub", "override")));
  }

  private static final class CloudClock extends Clock {
    private Instant instant;
    private final ZoneOffset zone;

    private CloudClock(Clock base) {
      this.instant = base.instant();
      this.zone = ZoneOffset.UTC;
    }

    void advance(Duration duration) {
      instant = instant.plus(duration);
    }

    @Override
    public ZoneOffset getZone() {
      return zone;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return instant;
    }
  }
}
