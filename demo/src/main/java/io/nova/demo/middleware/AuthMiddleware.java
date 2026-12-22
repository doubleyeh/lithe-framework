package io.nova.demo.middleware;

import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.data.Entities.SysUser;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.service.AuthService;
import io.nova.demo.service.PermissionService;
import io.nova.demo.support.CurrentUser;
import io.nova.demo.support.JwtTokens;
import io.nova.web.Middleware;
import io.nova.web.RequestContext;
import java.util.List;
import java.util.Set;

/** 认证中间件：解析 Bearer JWT、校验黑名单、加载用户与权限快照到 CurrentUser。 */
public final class AuthMiddleware implements Middleware {

  private static final Set<String> PUBLIC_PATHS = Set.of(
      "/auth/login", "/auth/captcha", "/auth/refresh");

  private static final Set<String> PASSWORD_CHANGE_ALLOWED = Set.of(
      "/auth/password", "/auth/logout", "/auth/refresh", "/auth/permissions");

  private final JwtTokens tokens;
  private final SqlRepo repo;
  private final AuthService auth;
  private final PermissionService permissions;

  public AuthMiddleware(JwtTokens tokens, SqlRepo repo, AuthService auth,
                        PermissionService permissions) {
    this.tokens = tokens;
    this.repo = repo;
    this.auth = auth;
    this.permissions = permissions;
  }

  @Override
  public void apply(RequestContext request, io.nova.web.ResponseContext response, io.nova.web.Next next) throws Exception {
    String path = request.path();
    if (isPublic(path)) {
      next.run();
      return;
    }
    String header = request.header("Authorization");
    if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED);
    }
    String token = header.substring(7).trim();
    if (token.isEmpty() || auth.isBlacklisted(token)) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED);
    }
    JwtTokens.AccessClaims claims;
    try {
      claims = tokens.verifyAccess(token);
    } catch (RuntimeException ex) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED);
    }
    SysUser user = repo.userById(claims.userId())
        .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    if (user.status() != 1) {
      throw new BusinessException(ErrorCode.UNAUTHORIZED);
    }
    var tenant = repo.tenantById(claims.tenantId())
        .orElseThrow(() -> new BusinessException(ErrorCode.TENANT_ABNORMAL));
    if (tenant.status() != 1) {
      throw new BusinessException(ErrorCode.TENANT_ABNORMAL);
    }
    boolean superUser = user.isSuper() == 1;
    List<String> codes = superUser ? List.of() : permissions.permCodes(user.id());
    CurrentUser.set(user.id(), tenant.id(), user.username(), superUser, codes, token);

    if (user.mustChangePassword() == 1 && !PASSWORD_CHANGE_ALLOWED.contains(path)) {
      throw new BusinessException(ErrorCode.PASSWORD_CHANGE_REQUIRED);
    }
    next.run();
  }

  private static boolean isPublic(String path) {
    if (PUBLIC_PATHS.contains(path)) {
      return true;
    }
    return path.startsWith("/files/") || path.startsWith("/actuator/")
        || path.startsWith("/mall/api/") || path.startsWith("/pay/callback/");
  }
}
