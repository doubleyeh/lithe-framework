package io.nova.demo.middleware;

import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.support.CurrentUser;
import io.nova.web.Middleware;
import io.nova.web.RequestContext;

/** 按钮/菜单权限校验：未登录由认证中间件拦截，这里只处理已登录用户的 403。 */
public final class PermissionMiddleware implements Middleware {

  @Override
  public void apply(RequestContext request, io.nova.web.ResponseContext response, io.nova.web.Next next) throws Exception {
    String required = RequiredPermissions.required(request.method().name(), request.path());
    if (required != null && CurrentUser.present() && !CurrentUser.hasPermission(required)) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
    next.run();
  }
}
