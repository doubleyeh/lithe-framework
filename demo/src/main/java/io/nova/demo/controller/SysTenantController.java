package io.nova.demo.controller;

import io.nova.aot.Body;
import io.nova.aot.Component;
import io.nova.aot.PathParam;
import io.nova.aot.QueryParam;
import io.nova.aot.Route;
import io.nova.common.HttpMethod;
import io.nova.demo.common.ApiResponse;
import io.nova.demo.common.PageResult;
import io.nova.demo.dto.Dtos.PackageChangeView;
import io.nova.demo.dto.Dtos.TenantCreateRequest;
import io.nova.demo.dto.Dtos.TenantCreateResponse;
import io.nova.demo.dto.Dtos.TenantExpireTimeRequest;
import io.nova.demo.dto.Dtos.TenantPackageChangeRequest;
import io.nova.demo.dto.Dtos.TenantView;
import io.nova.demo.service.TenantService;
import java.util.List;

/** 租户管理接口。 */
@Component
public class SysTenantController {

  private final TenantService tenantService;

  public SysTenantController(TenantService tenantService) {
    this.tenantService = tenantService;
  }

  public ApiResponse<PageResult<TenantView>> page(
      @QueryParam("tenantCode") String tenantCode,
      @QueryParam("status") String status,
      @QueryParam("pageNo") String pageNo,
      @QueryParam("pageSize") String pageSize) {
    Integer st = status == null || status.isBlank() ? null : Integer.valueOf(status);
    return ApiResponse.ok(tenantService.page(tenantCode, st,
        SysUserController.parseIntOrDefault(pageNo, 1),
        SysUserController.parseIntOrDefault(pageSize, 10)));
  }

  public ApiResponse<TenantCreateResponse> create(@Body TenantCreateRequest request) {
    return ApiResponse.ok(tenantService.create(request));
  }

  public ApiResponse<Void> changeStatus(@PathParam("tenantId") String tenantId,
                                        @QueryParam("status") String status) {
    tenantService.changeStatus(Long.parseLong(tenantId), Integer.parseInt(status));
    return ApiResponse.ok();
  }

  public ApiResponse<Void> expireTime(@PathParam("tenantId") String tenantId,
                                      @Body TenantExpireTimeRequest request) {
    tenantService.changeExpireTime(Long.parseLong(tenantId), request);
    return ApiResponse.ok();
  }

  public ApiResponse<Void> changePackage(@PathParam("tenantId") String tenantId,
                                         @Body TenantPackageChangeRequest request) {
    tenantService.changePackage(Long.parseLong(tenantId), request);
    return ApiResponse.ok();
  }

  public ApiResponse<List<PackageChangeView>> packageChanges(@PathParam("tenantId") String tenantId) {
    return ApiResponse.ok(tenantService.packageChanges(Long.parseLong(tenantId)));
  }
}
