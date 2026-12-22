package io.nova.demo.controller;

import io.nova.aot.Body;
import io.nova.aot.Component;
import io.nova.aot.PathParam;
import io.nova.aot.QueryParam;
import io.nova.aot.Route;
import io.nova.common.HttpMethod;
import io.nova.demo.common.ApiResponse;
import io.nova.demo.dto.Dtos.MenuSaveRequest;
import io.nova.demo.dto.Dtos.MenuTreeNode;
import io.nova.demo.service.MenuService;
import java.util.List;

/** 菜单管理接口，与 mini-mall SysMenuController 完全一致。 */
@Component
public class SysMenuController {

  private final MenuService menuService;

  public SysMenuController(MenuService menuService) {
    this.menuService = menuService;
  }

  public ApiResponse<List<MenuTreeNode>> tree(
      @QueryParam("status") String status,
      @QueryParam("menuType") String menuType) {
    Integer st = status == null || status.isBlank() ? null : Integer.valueOf(status);
    Integer mt = menuType == null || menuType.isBlank() ? null : Integer.valueOf(menuType);
    return ApiResponse.ok(menuService.tree(st, mt));
  }

  public ApiResponse<Long> create(@Body MenuSaveRequest request) {
    io.nova.demo.dto.MenuSaveRequestValidator.validate(request);
    return ApiResponse.ok(menuService.create(request));
  }

  public ApiResponse<Void> update(@PathParam("menuId") String menuId, @Body MenuSaveRequest request) {
    io.nova.demo.dto.MenuSaveRequestValidator.validate(request);
    menuService.update(Long.parseLong(menuId), request);
    return ApiResponse.ok();
  }

  public ApiResponse<Void> delete(@PathParam("menuId") String menuId) {
    menuService.delete(Long.parseLong(menuId));
    return ApiResponse.ok();
  }
}
