package io.nova.demo.controller;

import io.nova.aot.Component;
import io.nova.aot.QueryParam;
import io.nova.aot.Route;
import io.nova.common.HttpMethod;
import io.nova.demo.common.ApiResponse;
import io.nova.demo.common.PageResult;
import io.nova.demo.dto.Dtos.OperLogView;
import io.nova.demo.service.OperLogService;

/** 操作日志查询接口。 */
@Component
public class SysOperLogController {

  private final OperLogService operLogService;

  public SysOperLogController(OperLogService operLogService) {
    this.operLogService = operLogService;
  }

  public ApiResponse<PageResult<OperLogView>> page(
      @QueryParam("tenantId") String tenantId,
      @QueryParam("userId") String userId,
      @QueryParam("module") String module,
      @QueryParam("status") String status,
      @QueryParam("pageNo") String pageNo,
      @QueryParam("pageSize") String pageSize) {
    Long tid = tenantId == null || tenantId.isBlank() ? null : Long.valueOf(tenantId);
    Long uid = userId == null || userId.isBlank() ? null : Long.valueOf(userId);
    Integer st = status == null || status.isBlank() ? null : Integer.valueOf(status);
    return ApiResponse.ok(operLogService.page(tid, uid, module, st,
        SysUserController.parseIntOrDefault(pageNo, 1),
        SysUserController.parseIntOrDefault(pageSize, 10)));
  }
}
