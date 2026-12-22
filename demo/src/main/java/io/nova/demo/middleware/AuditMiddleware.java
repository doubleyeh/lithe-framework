package io.nova.demo.middleware;

import io.nova.demo.service.AuditService;
import io.nova.demo.support.CurrentUser;
import io.nova.web.Middleware;
import io.nova.web.RequestContext;

/** 写操作审计：成功请求记录操作日志，鉴权/校验失败由 service 自己记录。 */
public final class AuditMiddleware implements Middleware {

  private final AuditService audit;

  public AuditMiddleware(AuditService audit) {
    this.audit = audit;
  }

  @Override
  public void apply(RequestContext request, io.nova.web.ResponseContext response, io.nova.web.Next next) throws Exception {
    next.run();
    String method = request.method().name();
    if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)) {
      return;
    }
    String path = request.path();
    if (!path.startsWith("/system/") && !path.startsWith("/auth/")) {
      return;
    }
    String perm = RequiredPermissions.required(method, path);
    audit.record(moduleOf(path), perm, method + " " + path, null, 1, null,
        CurrentUser.present() ? CurrentUser.username() : null);
  }

  private static String moduleOf(String path) {
    if (path.startsWith("/system/users")) return "用户管理";
    if (path.startsWith("/system/roles")) return "角色管理";
    if (path.startsWith("/system/menus")) return "菜单管理";
    if (path.startsWith("/system/depts")) return "部门管理";
    if (path.startsWith("/system/tenants")) return "租户管理";
    if (path.startsWith("/system/packages")) return "套餐管理";
    if (path.startsWith("/system/dicts")) return "字典管理";
    if (path.startsWith("/system/oper-logs")) return "操作日志";
    if (path.startsWith("/auth/")) return "认证";
    return "其他";
  }
}
