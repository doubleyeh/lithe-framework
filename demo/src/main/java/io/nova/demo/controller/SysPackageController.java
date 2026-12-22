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
import io.nova.demo.dto.Dtos.PackageMenuSaveRequest;
import io.nova.demo.dto.Dtos.PackageSaveRequest;
import io.nova.demo.dto.Dtos.PackageView;
import io.nova.demo.service.PackageService;
import java.util.List;

/** 套餐管理接口。 */
@Component
public class SysPackageController {

  private final PackageService packageService;

  public SysPackageController(PackageService packageService) {
    this.packageService = packageService;
  }

  public ApiResponse<PageResult<PackageView>> page(
      @QueryParam("pageNo") String pageNo,
      @QueryParam("pageSize") String pageSize) {
    return ApiResponse.ok(packageService.list(SysUserController.parseIntOrDefault(pageNo, 1),
        SysUserController.parseIntOrDefault(pageSize, 10)));
  }

  public ApiResponse<Long> create(@Body PackageSaveRequest request) {
    return ApiResponse.ok(packageService.create(request));
  }

  public ApiResponse<Void> update(@PathParam("packageId") String packageId,
                                  @Body PackageSaveRequest request) {
    packageService.update(Long.parseLong(packageId), request);
    return ApiResponse.ok();
  }

  public ApiResponse<Void> disable(@PathParam("packageId") String packageId) {
    packageService.disable(Long.parseLong(packageId));
    return ApiResponse.ok();
  }

  public ApiResponse<List<MenuTreeNode>> grantableMenus(@PathParam("packageId") String packageId) {
    return ApiResponse.ok(packageService.grantableMenus(Long.parseLong(packageId)));
  }

  public ApiResponse<List<Long>> menus(@PathParam("packageId") String packageId) {
    return ApiResponse.ok(packageService.menus(Long.parseLong(packageId)));
  }

  public ApiResponse<Void> saveMenus(@PathParam("packageId") String packageId,
                                     @Body PackageMenuSaveRequest request) {
    packageService.saveMenus(Long.parseLong(packageId), request);
    return ApiResponse.ok();
  }
}
