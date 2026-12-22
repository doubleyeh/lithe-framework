package io.nova.demo.support;

import io.nova.security.HmacJwtService;
import io.nova.security.JwtClaims;
import io.nova.security.JwtConfig;
import io.nova.security.JwtService;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 访问令牌与刷新令牌。两种令牌用不同的 JwtConfig 控制 TTL。 */
public final class JwtTokens {

  private final JwtService access;
  private final JwtService refresh;
  private final long accessTtlSeconds;

  public JwtTokens(DemoConfig config, io.nova.json.JsonCodec codec) {
    JwtConfig base =
        JwtConfig.builder()
            .secret(config.jwtSecret())
            .issuer("nova-rbac-demo")
            .defaultTtl(Duration.ofSeconds(config.accessTtlSeconds()))
            .build();
    JwtConfig refreshConfig =
        JwtConfig.builder()
            .secret(config.jwtSecret())
            .issuer("nova-rbac-demo")
            .defaultTtl(Duration.ofSeconds(config.refreshTtlSeconds()))
            .build();
    this.access = new HmacJwtService(base, codec);
    this.refresh = new HmacJwtService(refreshConfig, codec);
    this.accessTtlSeconds = config.accessTtlSeconds();
  }

  public String issueAccess(long userId, long tenantId, String username, boolean superUser) {
    Map<String, Object> claims = new LinkedHashMap<>();
    claims.put("uid", userId);
    claims.put("tid", tenantId);
    claims.put("name", username);
    claims.put("super", superUser);
    claims.put("type", "access");
    claims.put("jti", java.util.UUID.randomUUID().toString());
    return access.issue(String.valueOf(userId), claims);
  }

  public String issueRefresh(long userId, long tenantId, String deviceId) {
    Map<String, Object> claims = new LinkedHashMap<>();
    claims.put("uid", userId);
    claims.put("tid", tenantId);
    claims.put("device", deviceId == null ? "" : deviceId);
    claims.put("jti", java.util.UUID.randomUUID().toString());
    claims.put("type", "refresh");
    return refresh.issue(String.valueOf(userId), claims);
  }

  public AccessClaims verifyAccess(String token) {
    JwtClaims claims = access.verify(token);
    if (!"access".equals(String.valueOf(claims.claims().get("type")))) {
      throw new IllegalArgumentException("not an access token");
    }
    return new AccessClaims(
        longClaim(claims, "uid"),
        longClaim(claims, "tid"),
        String.valueOf(claims.claims().get("name")),
        Boolean.TRUE.equals(claims.claims().get("super")));
  }

  public RefreshClaims verifyRefresh(String token) {
    JwtClaims claims = refresh.verify(token);
    if (!"refresh".equals(String.valueOf(claims.claims().get("type")))) {
      throw new IllegalArgumentException("not a refresh token");
    }
    return new RefreshClaims(longClaim(claims, "uid"), longClaim(claims, "tid"));
  }

  public long accessTtlSeconds() {
    return accessTtlSeconds;
  }

  private static long longClaim(JwtClaims claims, String key) {
    Object value = claims.claims().get(key);
    if (value instanceof Number n) {
      return n.longValue();
    }
    if (value instanceof String s) {
      return Long.parseLong(s);
    }
    throw new IllegalArgumentException("claim " + key + " missing");
  }

  public record AccessClaims(long userId, long tenantId, String username, boolean superUser) {}

  public record RefreshClaims(long userId, long tenantId) {}
}
