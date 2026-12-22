package io.nova.demo.middleware;

import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.service.PermissionService;
import io.nova.demo.support.DemoConfig;
import io.nova.demo.support.CurrentUser;
import io.nova.web.Middleware;
import io.nova.web.RequestContext;

/** 登录 IP 限流 + 权限刷新接口限流。 */
public final class RateLimitMiddleware implements Middleware {

  private final PermissionService permissions;
  private final int loginLimit;

  public RateLimitMiddleware(PermissionService permissions, DemoConfig config) {
    this.permissions = permissions;
    this.loginLimit = config.loginLimitPerMinute();
  }

  @Override
  public void apply(RequestContext request, io.nova.web.ResponseContext response, io.nova.web.Next next) throws Exception {
    String path = request.path();
    if ("/auth/login".equals(path)) {
      String ip = request.remoteAddress() == null ? "unknown" : request.remoteAddress();
      if (!permissions.allow("login:" + ip, loginLimit)) {
        throw new BusinessException(ErrorCode.IP_RATE_LIMITED);
      }
    } else if ("/auth/permissions".equals(path) && CurrentUser.present()) {
      if (!permissions.allow("perm:" + CurrentUser.userId(), 30)) {
        throw new BusinessException(ErrorCode.IP_RATE_LIMITED);
      }
    }
    next.run();
  }
}
