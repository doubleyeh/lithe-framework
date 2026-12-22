package io.nova.demo.controller;

import io.nova.aot.Body;
import io.nova.aot.Component;
import io.nova.aot.PathParam;
import io.nova.aot.QueryParam;
import io.nova.aot.Route;
import io.nova.common.HttpMethod;
import io.nova.demo.common.ApiResponse;
import io.nova.demo.common.PageResult;
import io.nova.demo.dto.Dtos.MenuTreeNode;
import io.nova.demo.dto.Dtos.RoleCreateRequest;
import io.nova.demo.dto.Dtos.RoleMenuGrantRequest;
import io.nova.demo.dto.Dtos.RoleView;
import io.nova.demo.service.RoleService;
import java.util.List;

/** 角色管理接口，与 mini-mall SysRoleController 完全一致。 */
@Component
public class SysRoleController {

  private final RoleService roleService;

  public SysRoleController(RoleService roleService) {
    this.roleService = roleService;
  }

  public ApiResponse<PageResult<RoleView>> page(
      @QueryParam("roleName") String roleName,
      @QueryParam("status") String status,
      @QueryParam("pageNo") String pageNo,
      @QueryParam("pageSize") String pageSize) {
    Integer st = status == null || status.isBlank() ? null : Integer.valueOf(status);
    return ApiResponse.ok(roleService.page(roleName, st,
        SysUserController.parseIntOrDefault(pageNo, 1),
        SysUserController.parseIntOrDefault(pageSize, 10)));
  }

  public ApiResponse<Long> create(@Body RoleCreateRequest request) {
    io.nova.demo.dto.RoleCreateRequestValidator.validate(request);
    return ApiResponse.ok(roleService.create(request));
  }

  public ApiResponse<Void> update(@PathParam("roleId") String roleId,
                                  @Body RoleCreateRequest request) {
    io.nova.demo.dto.RoleCreateRequestValidator.validate(request);
    roleService.update(Long.parseLong(roleId), request);
    return ApiResponse.ok();
  }

  public ApiResponse<Void> delete(@PathParam("roleId") String roleId) {
    roleService.delete(Long.parseLong(roleId));
    return ApiResponse.ok();
  }

  public ApiResponse<Void> changeStatus(@PathParam("roleId") String roleId,
                                        @QueryParam("status") String status) {
    roleService.changeStatus(Long.parseLong(roleId), Integer.parseInt(status));
    return ApiResponse.ok();
  }

  public ApiResponse<List<MenuTreeNode>> grantableMenus(@PathParam("roleId") String roleId) {
    return ApiResponse.ok(roleService.grantableMenus(Long.parseLong(roleId)));
  }

  public ApiResponse<List<Long>> grantedMenus(@PathParam("roleId") String roleId) {
    return ApiResponse.ok(roleService.grantedMenus(Long.parseLong(roleId)));
  }

  public ApiResponse<Void> grantMenus(@PathParam("roleId") String roleId,
                                      @Body RoleMenuGrantRequest request) {
    roleService.grantMenus(Long.parseLong(roleId), request);
    return ApiResponse.ok();
  }
}
