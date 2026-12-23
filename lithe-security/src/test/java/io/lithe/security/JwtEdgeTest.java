package io.lithe.security;

import static org.junit.jupiter.api.Assertions.*;

import io.lithe.json.LitheJsonException;
import io.lithe.json.jackson.JacksonJsonCodec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class JwtEdgeTest {

  private static final String SECRET = "0123456789abcdef0123456789abcdef";
  private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
  private static final Base64.Decoder B64D = Base64.getUrlDecoder();

  private static HmacJwtService service() {
    return new HmacJwtService(
        JwtConfig.builder()
            .secret(SECRET)
            .issuer("lithe")
            .defaultTtl(java.time.Duration.ofMinutes(5))
            .build(),
        new JacksonJsonCodec(io.lithe.json.JsonConfig.builder().build()));
  }

  private static String sign(String input) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return B64.encodeToString(mac.doFinal(input.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception ex) {
      throw new RuntimeException(ex);
    }
  }

  private static String token(String headerJson, String payloadJson) {
    String header = B64.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8));
    String payload = B64.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
    return header + "." + payload + "." + sign(header + "." + payload);
  }

  @Test
  void issuesAndValidatesTokensWithClaims() {
    HmacJwtService jwt = service();
    String token = jwt.issue("user", Map.of("role", "admin"));
    JwtClaims claims = jwt.verify(token);
    assertEquals("user", claims.subject());
    assertEquals("lithe", claims.issuer());
    assertEquals("admin", claims.claims().get("role"));
    assertNotNull(claims.issuedAt());
    assertNotNull(claims.expiresAt());
    assertEquals(java.util.List.of(), claims.authorities());
    assertEquals(
        java.util.List.of("ADMIN"),
        jwt.verify(jwt.issue("user", Map.of("authorities", java.util.List.of("ADMIN"))))
            .authorities());

    assertThrows(IllegalArgumentException.class, () -> jwt.issue(" ", Map.of()));
    assertThrows(LitheSecurityException.class, () -> jwt.issue("user", Map.of("sub", "x")));
    HmacJwtService badCodec =
        new HmacJwtService(
            JwtConfig.builder()
                .secret(SECRET)
                .issuer("lithe")
                .defaultTtl(java.time.Duration.ofSeconds(5))
                .build(),
            new io.lithe.json.JsonCodec() {
              public byte[] encode(Object value) throws LitheJsonException {
                throw new LitheJsonException(LitheJsonException.Reason.ENCODE_FAILED, "fail");
              }

              public <T> T decode(byte[] data, java.lang.reflect.Type type)
                  throws LitheJsonException {
                return null;
              }
            });
    LitheSecurityException encodeEx =
        assertThrows(LitheSecurityException.class, () -> badCodec.issue("user", Map.of()));
    assertEquals(LitheSecurityException.Reason.INVALID_CONFIGURATION, encodeEx.reason());
  }

  @Test
  void rejectsMalformedAndTamperedTokens() {
    HmacJwtService jwt = service();
    long now = Instant.now().getEpochSecond();
    assertEquals(
        LitheSecurityException.Reason.INVALID_TOKEN,
        assertThrows(LitheSecurityException.class, () -> jwt.verify(null)).reason());
    assertThrows(LitheSecurityException.class, () -> jwt.verify(""));
    assertThrows(LitheSecurityException.class, () -> jwt.verify("a.b"));
    assertThrows(LitheSecurityException.class, () -> jwt.verify("a..b"));
    String valid = jwt.issue("user", Map.of());
    String[] parts = valid.split("\\.");
    String badSig = parts[0] + "." + parts[1] + "." + B64.encodeToString(new byte[] {1, 2, 3});
    assertThrows(LitheSecurityException.class, () -> jwt.verify(badSig));
    String sig = parts[2];
    char original = sig.charAt(2);
    String tampered =
        parts[0]
            + "."
            + parts[1]
            + "."
            + sig.substring(0, 2)
            + (original == 'A' ? 'B' : 'A')
            + sig.substring(3);
    assertThrows(LitheSecurityException.class, () -> jwt.verify(tampered));
    // wrong signature encoding
    String badEncoding = parts[0] + "." + parts[1] + ".!!!";
    assertThrows(LitheSecurityException.class, () -> jwt.verify(badEncoding));
    // invalid header alg
    String payload =
        "{\"iss\":\"lithe\",\"sub\":\"u\",\"iat\":" + now + ",\"exp\":" + (now + 60) + "}";
    assertThrows(
        LitheSecurityException.class,
        () -> jwt.verify(token("{\"alg\":\"none\",\"typ\":\"JWT\"}", payload)));
    // wrong issuer
    String wrongIssuer = payload.replace("lithe", "other");
    assertThrows(
        LitheSecurityException.class,
        () -> jwt.verify(token("{\"alg\":\"HS256\",\"typ\":\"JWT\"}", wrongIssuer)));
    // expired
    String expiredPayload =
        "{\"iss\":\"lithe\",\"sub\":\"u\",\"iat\":" + (now - 100) + ",\"exp\":" + (now - 10) + "}";
    LitheSecurityException expired =
        assertThrows(
            LitheSecurityException.class,
            () -> jwt.verify(token("{\"alg\":\"HS256\",\"typ\":\"JWT\"}", expiredPayload)));
    assertEquals(LitheSecurityException.Reason.TOKEN_EXPIRED, expired.reason());
    // missing sub claim
    assertThrows(
        LitheSecurityException.class,
        () ->
            jwt.verify(
                token(
                    "{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                    "{\"iss\":\"lithe\",\"iat\":" + now + ",\"exp\":" + (now + 60) + "}")));
    // non-numeric exp
    assertThrows(
        LitheSecurityException.class,
        () ->
            jwt.verify(
                token(
                    "{\"alg\":\"HS256\",\"typ\":\"JWT\"}",
                    "{\"iss\":\"lithe\",\"sub\":\"u\",\"iat\":\"x\",\"exp\":" + (now + 60) + "}")));
    // malformed payload json
    assertThrows(
        LitheSecurityException.class,
        () -> jwt.verify(token("{\"alg\":\"HS256\",\"typ\":\"JWT\"}", "not-json")));
    // null payload json
    assertThrows(
        LitheSecurityException.class,
        () -> jwt.verify(token("{\"alg\":\"HS256\",\"typ\":\"JWT\"}", "null")));
    // invalid base64 header/payload
    String badParts = "!!!.@@@." + sign("!!!.@@@");
    assertThrows(LitheSecurityException.class, () -> jwt.verify(badParts));
    // custom clock: expired token from issue
    HmacJwtService oldClock =
        new HmacJwtService(
            JwtConfig.builder()
                .secret(SECRET)
                .issuer("lithe")
                .defaultTtl(java.time.Duration.ofSeconds(1))
                .build(),
            new JacksonJsonCodec(io.lithe.json.JsonConfig.builder().build()),
            Clock.fixed(Instant.parse("2020-01-01T00:00:00Z"), ZoneOffset.UTC));
    String oldToken = oldClock.issue("user", Map.of());
    assertThrows(LitheSecurityException.class, () -> jwt.verify(oldToken));
  }
}
