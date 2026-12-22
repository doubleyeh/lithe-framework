package io.nova.demo;

import io.nova.di.BeanFactory;
import io.nova.demo.controller.AuthController;
import io.nova.demo.controller.SysDeptController;
import io.nova.demo.controller.SysDictController;
import io.nova.demo.controller.SysMenuController;
import io.nova.demo.controller.SysOperLogController;
import io.nova.demo.controller.SysPackageController;
import io.nova.demo.controller.SysRoleController;
import io.nova.demo.controller.SysTenantController;
import io.nova.demo.controller.SysUserController;
import io.nova.demo.dto.Dtos.ChangePasswordRequest;
import io.nova.demo.dto.Dtos.DeptSaveRequest;
import io.nova.demo.dto.Dtos.DictDataSaveRequest;
import io.nova.demo.dto.Dtos.DictTypeSaveRequest;
import io.nova.demo.dto.Dtos.LoginRequest;
import io.nova.demo.dto.Dtos.MenuSaveRequest;
import io.nova.demo.dto.Dtos.PackageMenuSaveRequest;
import io.nova.demo.dto.Dtos.PackageSaveRequest;
import io.nova.demo.dto.Dtos.RefreshTokenRequest;
import io.nova.demo.dto.Dtos.RoleCreateRequest;
import io.nova.demo.dto.Dtos.RoleMenuGrantRequest;
import io.nova.demo.dto.Dtos.TenantCreateRequest;
import io.nova.demo.dto.Dtos.TenantExpireTimeRequest;
import io.nova.demo.dto.Dtos.TenantPackageChangeRequest;
import io.nova.demo.dto.Dtos.UserSaveRequest;
import io.nova.starter.ApplicationBuilder;
import java.util.function.Supplier;

/**
 * 手动注册路由。nova AOT 把 @QueryParam 一律视为必填，而前端会省略值为 null 的查询参数；
 * 这里从 RequestContext 直接读取可选参数，保证与 mini-mall 的 required=false 语义一致。
 */
public final class Routes {

  private Routes() {}

  public static void register(ApplicationBuilder app, Supplier<BeanFactory> beans) {
    auth(app, beans);
    users(app, beans);
    roles(app, beans);
    menus(app, beans);
    depts(app, beans);
    tenants(app, beans);
    packages(app, beans);
    dicts(app, beans);
    operLogs(app, beans);
  }

  private static void auth(ApplicationBuilder app, Supplier<BeanFactory> beans) {
    app.post("/auth/login", (req, res) -> res.json(Api.ok(
        beans.get().getBean(AuthController.class).login(req.jsonBody(LoginRequest.class)))));
    app.get("/auth/captcha", (req, res) -> res.json(Api.ok(
        beans.get().getBean(AuthController.class).captcha())));
    app.post("/auth/refresh", (req, res) -> res.json(Api.ok(
        beans.get().getBean(AuthController.class).refresh(req.jsonBody(RefreshTokenRequest.class)))));
    app.post("/auth/logout", (req, res) -> {
      beans.get().getBean(AuthController.class).logout();
      res.json(Api.ok(null));
    });
    app.post("/auth/password", (req, res) -> {
      beans.get().getBean(AuthController.class).changePassword(req.jsonBody(ChangePasswordRequest.class));
      res.json(Api.ok(null));
    });
    app.get("/auth/permissions", (req, res) -> res.json(Api.ok(
        beans.get().getBean(AuthController.class).permissions())));
  }

  private static void users(ApplicationBuilder app, Supplier<BeanFactory> beans) {
    app.get("/system/users", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysUserController.class).page(
            req.queryParam("username"), req.queryParam("deptId"),
            req.queryParam("status"), req.queryParam("pageNo"), req.queryParam("pageSize")))));
    app.get("/system/users/{userId}", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysUserController.class).detail(req.pathParam("userId")))));
    app.post("/system/users", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysUserController.class).create(req.jsonBody(UserSaveRequest.class)))));
    app.put("/system/users/{userId}", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysUserController.class).update(
            req.pathParam("userId"), req.jsonBody(UserSaveRequest.class)))));
    app.delete("/system/users/{userId}", (req, res) -> {
      beans.get().getBean(SysUserController.class).delete(req.pathParam("userId"));
      res.json(Api.ok(null));
    });
    app.put("/system/users/{userId}/status", (req, res) -> {
      beans.get().getBean(SysUserController.class).changeStatus(
          req.pathParam("userId"), req.queryParam("status"));
      res.json(Api.ok(null));
    });
    app.post("/system/users/{userId}/password/reset", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysUserController.class).resetPassword(req.pathParam("userId")))));
    app.post("/system/users/{userId}/unlock", (req, res) -> {
      beans.get().getBean(SysUserController.class).unlock(req.pathParam("userId"));
      res.json(Api.ok(null));
    });
  }

  private static void roles(ApplicationBuilder app, Supplier<BeanFactory> beans) {
    app.get("/system/roles", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysRoleController.class).page(
            req.queryParam("roleName"), req.queryParam("status"),
            req.queryParam("pageNo"), req.queryParam("pageSize")))));
    app.post("/system/roles", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysRoleController.class).create(req.jsonBody(RoleCreateRequest.class)))));
    app.put("/system/roles/{roleId}", (req, res) -> {
      beans.get().getBean(SysRoleController.class).update(
          req.pathParam("roleId"), req.jsonBody(RoleCreateRequest.class));
      res.json(Api.ok(null));
    });
    app.delete("/system/roles/{roleId}", (req, res) -> {
      beans.get().getBean(SysRoleController.class).delete(req.pathParam("roleId"));
      res.json(Api.ok(null));
    });
    app.put("/system/roles/{roleId}/status", (req, res) -> {
      beans.get().getBean(SysRoleController.class).changeStatus(
          req.pathParam("roleId"), req.queryParam("status"));
      res.json(Api.ok(null));
    });
    app.get("/system/roles/{roleId}/menus/grantable", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysRoleController.class).grantableMenus(req.pathParam("roleId")))));
    app.get("/system/roles/{roleId}/menus", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysRoleController.class).grantedMenus(req.pathParam("roleId")))));
    app.put("/system/roles/{roleId}/menus", (req, res) -> {
      beans.get().getBean(SysRoleController.class).grantMenus(
          req.pathParam("roleId"), req.jsonBody(RoleMenuGrantRequest.class));
      res.json(Api.ok(null));
    });
  }

  private static void menus(ApplicationBuilder app, Supplier<BeanFactory> beans) {
    app.get("/system/menus/tree", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysMenuController.class).tree(
            req.queryParam("status"), req.queryParam("menuType")))));
    app.post("/system/menus", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysMenuController.class).create(req.jsonBody(MenuSaveRequest.class)))));
    app.put("/system/menus/{menuId}", (req, res) -> {
      beans.get().getBean(SysMenuController.class).update(
          req.pathParam("menuId"), req.jsonBody(MenuSaveRequest.class));
      res.json(Api.ok(null));
    });
    app.delete("/system/menus/{menuId}", (req, res) -> {
      beans.get().getBean(SysMenuController.class).delete(req.pathParam("menuId"));
      res.json(Api.ok(null));
    });
  }

  private static void depts(ApplicationBuilder app, Supplier<BeanFactory> beans) {
    app.get("/system/depts/tree", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysDeptController.class).tree())));
    app.post("/system/depts", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysDeptController.class).create(req.jsonBody(DeptSaveRequest.class)))));
    app.put("/system/depts/{deptId}", (req, res) -> {
      beans.get().getBean(SysDeptController.class).update(
          req.pathParam("deptId"), req.jsonBody(DeptSaveRequest.class));
      res.json(Api.ok(null));
    });
    app.delete("/system/depts/{deptId}", (req, res) -> {
      beans.get().getBean(SysDeptController.class).delete(req.pathParam("deptId"));
      res.json(Api.ok(null));
    });
  }

  private static void tenants(ApplicationBuilder app, Supplier<BeanFactory> beans) {
    app.get("/system/tenants", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysTenantController.class).page(
            req.queryParam("tenantCode"), req.queryParam("status"),
            req.queryParam("pageNo"), req.queryParam("pageSize")))));
    app.post("/system/tenants", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysTenantController.class).create(
            req.jsonBody(TenantCreateRequest.class)))));
    app.put("/system/tenants/{tenantId}/status", (req, res) -> {
      beans.get().getBean(SysTenantController.class).changeStatus(
          req.pathParam("tenantId"), req.queryParam("status"));
      res.json(Api.ok(null));
    });
    app.put("/system/tenants/{tenantId}/expire-time", (req, res) -> {
      beans.get().getBean(SysTenantController.class).expireTime(
          req.pathParam("tenantId"), req.jsonBody(TenantExpireTimeRequest.class));
      res.json(Api.ok(null));
    });
    app.put("/system/tenants/{tenantId}/package", (req, res) -> {
      beans.get().getBean(SysTenantController.class).changePackage(
          req.pathParam("tenantId"), req.jsonBody(TenantPackageChangeRequest.class));
      res.json(Api.ok(null));
    });
    app.get("/system/tenants/{tenantId}/package-changes", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysTenantController.class).packageChanges(req.pathParam("tenantId")))));
  }

  private static void packages(ApplicationBuilder app, Supplier<BeanFactory> beans) {
    app.get("/system/packages", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysPackageController.class).page(
            req.queryParam("pageNo"), req.queryParam("pageSize")))));
    app.post("/system/packages", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysPackageController.class).create(
            req.jsonBody(PackageSaveRequest.class)))));
    app.put("/system/packages/{packageId}", (req, res) -> {
      beans.get().getBean(SysPackageController.class).update(
          req.pathParam("packageId"), req.jsonBody(PackageSaveRequest.class));
      res.json(Api.ok(null));
    });
    app.put("/system/packages/{packageId}/disable", (req, res) -> {
      beans.get().getBean(SysPackageController.class).disable(req.pathParam("packageId"));
      res.json(Api.ok(null));
    });
    app.get("/system/packages/{packageId}/menus/grantable", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysPackageController.class).grantableMenus(req.pathParam("packageId")))));
    app.get("/system/packages/{packageId}/menus", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysPackageController.class).menus(req.pathParam("packageId")))));
    app.put("/system/packages/{packageId}/menus", (req, res) -> {
      beans.get().getBean(SysPackageController.class).saveMenus(
          req.pathParam("packageId"), req.jsonBody(PackageMenuSaveRequest.class));
      res.json(Api.ok(null));
    });
  }

  private static void dicts(ApplicationBuilder app, Supplier<BeanFactory> beans) {
    app.get("/system/dicts/types", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysDictController.class).pageTypes(
            req.queryParam("dictType"), req.queryParam("dictName"),
            req.queryParam("pageNo"), req.queryParam("pageSize")))));
    app.post("/system/dicts/types", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysDictController.class).createType(
            req.jsonBody(DictTypeSaveRequest.class)))));
    app.put("/system/dicts/types/{typeId}", (req, res) -> {
      beans.get().getBean(SysDictController.class).updateType(
          req.pathParam("typeId"), req.jsonBody(DictTypeSaveRequest.class));
      res.json(Api.ok(null));
    });
    app.delete("/system/dicts/types/{typeId}", (req, res) -> {
      beans.get().getBean(SysDictController.class).deleteType(req.pathParam("typeId"));
      res.json(Api.ok(null));
    });
    app.get("/system/dicts/types/{dictType}/data", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysDictController.class).listData(req.pathParam("dictType")))));
    app.post("/system/dicts/data", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysDictController.class).createData(
            req.jsonBody(DictDataSaveRequest.class)))));
    app.put("/system/dicts/data/{dataId}", (req, res) -> {
      beans.get().getBean(SysDictController.class).updateData(
          req.pathParam("dataId"), req.jsonBody(DictDataSaveRequest.class));
      res.json(Api.ok(null));
    });
    app.delete("/system/dicts/data/{dataId}", (req, res) -> {
      beans.get().getBean(SysDictController.class).deleteData(req.pathParam("dataId"));
      res.json(Api.ok(null));
    });
    app.get("/system/dicts/values/{dictType}", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysDictController.class).values(req.pathParam("dictType")))));
  }

  private static void operLogs(ApplicationBuilder app, Supplier<BeanFactory> beans) {
    app.get("/system/oper-logs", (req, res) -> res.json(Api.ok(
        beans.get().getBean(SysOperLogController.class).page(
            req.queryParam("tenantId"), req.queryParam("userId"), req.queryParam("module"),
            req.queryParam("status"), req.queryParam("pageNo"), req.queryParam("pageSize")))));
  }

  private static final class Api {
    @SuppressWarnings("unchecked")
    static <T> io.nova.demo.common.ApiResponse<T> ok(T value) {
      if (value instanceof io.nova.demo.common.ApiResponse<?> response) {
        return (io.nova.demo.common.ApiResponse<T>) response;
      }
      return io.nova.demo.common.ApiResponse.ok(value);
    }
  }
}
