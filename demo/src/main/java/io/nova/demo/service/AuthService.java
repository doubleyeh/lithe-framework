package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.data.Transactional;
import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.data.Entities.SysUser;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.dto.Dtos.CaptchaView;
import io.nova.demo.dto.Dtos.ChangePasswordRequest;
import io.nova.demo.dto.Dtos.LoginRequest;
import io.nova.demo.dto.Dtos.LoginResponse;
import io.nova.demo.dto.Dtos.PermissionSnapshot;
import io.nova.demo.dto.Dtos.RefreshTokenRequest;
import io.nova.demo.dto.Dtos.RefreshTokenResponse;
import io.nova.demo.support.CurrentUser;
import io.nova.demo.support.DemoConfig;
import io.nova.demo.support.Ids;
import io.nova.demo.support.JwtTokens;
import io.nova.demo.support.Passwords;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 认证服务：登录、验证码、刷新、登出、改密、权限快照。 */
@Component
public class AuthService {

  private static final String BLANK_PNG =
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFAAH/q842iQAAAABJRU5ErkJggg==";

  private final SqlRepo repo;
  private final JwtTokens tokens;
  private final PermissionService permissions;
  private final AuditService audit;
  private final Map<String, String> captchas = new ConcurrentHashMap<>();
  private final Map<String, Long> captchaTimes = new ConcurrentHashMap<>();
  private final Map<String, Long> blacklist = new ConcurrentHashMap<>();

  public AuthService(SqlRepo repo, JwtTokens tokens, PermissionService permissions,
                     AuditService audit, DemoConfig config) {
    this.repo = repo;
    this.tokens = tokens;
    this.permissions = permissions;
    this.audit = audit;
  }

  public void blacklist(String token) {
    if (token != null) {
      blacklist.put(token, System.currentTimeMillis() + tokens.accessTtlSeconds() * 1000);
    }
  }

  public boolean isBlacklisted(String token) {
    Long expires = blacklist.get(token);
    if (expires == null) {
      return false;
    }
    if (expires < System.currentTimeMillis()) {
      blacklist.remove(token);
      return false;
    }
    return true;
  }

  public CaptchaView captcha() {
    String id = UUID.randomUUID().toString();
    String answer = String.valueOf(1000 + (int) (Math.random() * 9000));
    captchas.put(id, answer);
    captchaTimes.put(id, System.currentTimeMillis());
    captchas.keySet().removeIf(k -> System.currentTimeMillis() - captchaTimes.getOrDefault(k, 0L) > 120_000L);
    return new CaptchaView(id, "data:image/png;base64," + BLANK_PNG);
  }

  @Transactional(dataSource = "primary", noRollbackFor = BusinessException.class)
  public LoginResponse login(LoginRequest request) {
    require(request != null && request.tenantCode() != null && request.username() != null
        && request.password() != null, ErrorCode.PARAM_INVALID);
    var tenant = repo.tenantByCode(request.tenantCode())
        .orElseThrow(() -> new BusinessException(ErrorCode.LOGIN_FAILED));
    if (tenant.status() != 1
        || (tenant.expireTime() != null && tenant.expireTime().isBefore(LocalDateTime.now()))) {
      throw new BusinessException(ErrorCode.LOGIN_FAILED);
    }
    SysUser user = repo.userByUsername(tenant.id(), request.username())
        .orElseThrow(() -> new BusinessException(ErrorCode.LOGIN_FAILED));
    if (user.status() != 1) {
      throw new BusinessException(ErrorCode.LOGIN_FAILED);
    }
    if (user.lockTime() != null && user.lockTime().isAfter(LocalDateTime.now())) {
      throw new BusinessException(ErrorCode.ACCOUNT_LOCKED);
    }
    if (user.loginFailCount() >= 3) {
      if (request.captchaId() == null || request.captchaCode() == null) {
        throw new BusinessException(ErrorCode.CAPTCHA_REQUIRED);
      }
      String answer = captchas.remove(request.captchaId());
      captchaTimes.remove(request.captchaId());
      if (answer == null || !answer.equals(request.captchaCode())) {
        throw new BusinessException(ErrorCode.CAPTCHA_INVALID);
      }
    }
    if (!Passwords.matches(request.password(), user.password())) {
      int fail = user.loginFailCount() + 1;
      LocalDateTime lock = fail >= 5 ? LocalDateTime.now().plusMinutes(15) : null;
      repo.recordLoginFailure(user.id(), fail, lock);
      audit.record("认证", "auth:login", "POST /auth/login", null, 0, "用户名或密码错误", null);
      throw new BusinessException(ErrorCode.LOGIN_FAILED);
    }
    repo.recordLoginFailure(user.id(), 0, null);

    String deviceId = request.deviceId() == null || request.deviceId().isBlank()
        ? UUID.randomUUID().toString() : request.deviceId();
    String access = tokens.issueAccess(user.id(), tenant.id(), user.username(), user.isSuper() == 1);
    String refresh = tokens.issueRefresh(user.id(), tenant.id(), deviceId);
    List<String> codes = user.isSuper() == 1 ? List.of() : permissions.permCodes(user.id());
    var tree = user.isSuper() == 1
        ? PermissionService.menuTreeOf(repo.allMenus(1, null).stream()
            .filter(m -> m.menuType() <= 2).toList())
        : permissions.menuTree(user.id());
    audit.record("认证", "auth:login", "POST /auth/login", null, 1, null, user.username());
    return new LoginResponse(access, refresh, deviceId, user.id(), tenant.id(),
        user.isSuper() == 1, user.mustChangePassword() == 1, user.nickname(), tree, codes);
  }

  public RefreshTokenResponse refresh(RefreshTokenRequest request) {
    require(request != null && request.refreshToken() != null, ErrorCode.PARAM_INVALID);
    JwtTokens.RefreshClaims claims = tokens.verifyRefresh(request.refreshToken());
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
    String access = tokens.issueAccess(user.id(), tenant.id(), user.username(), user.isSuper() == 1);
    String refresh = tokens.issueRefresh(user.id(), tenant.id(), null);
    return new RefreshTokenResponse(access, refresh, tokens.accessTtlSeconds());
  }

  public void logout() {
    if (CurrentUser.present()) {
      blacklist(CurrentUser.token());
    }
  }

  @Transactional
  public void changePassword(ChangePasswordRequest request) {
    require(request != null && request.oldPassword() != null && request.newPassword() != null,
        ErrorCode.PARAM_INVALID);
    String pwd = request.newPassword();
    require(pwd.length() >= 8 && pwd.length() <= 32
        && pwd.matches("^(?=.*[A-Za-z])(?=.*\\d).*$"), ErrorCode.PARAM_INVALID);
    SysUser user = repo.userById(CurrentUser.userId())
        .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    if (!Passwords.matches(request.oldPassword(), user.password())) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "原密码不正确");
    }
    repo.setUserPassword(user.id(), Passwords.encode(pwd), 0, LocalDateTime.now());
    blacklist(CurrentUser.token());
    audit.record("认证", "auth:password", "POST /auth/password", null, 1, null,
        CurrentUser.username());
  }

  public PermissionSnapshot currentPermissions() {
    if (CurrentUser.superUser()) {
      return new PermissionSnapshot(
          PermissionService.menuTreeOf(repo.allMenus(1, null).stream()
              .filter(m -> m.menuType() <= 2).toList()), List.of());
    }
    return new PermissionSnapshot(permissions.menuTree(CurrentUser.userId()),
        permissions.permCodes(CurrentUser.userId()));
  }

  private static void require(boolean condition, ErrorCode code) {
    if (!condition) {
      throw new BusinessException(code);
    }
  }
}
