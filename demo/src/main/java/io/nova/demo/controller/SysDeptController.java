package io.nova.demo.controller;

import io.nova.aot.Body;
import io.nova.aot.Component;
import io.nova.aot.PathParam;
import io.nova.aot.Route;
import io.nova.common.HttpMethod;
import io.nova.demo.common.ApiResponse;
import io.nova.demo.dto.Dtos.DeptSaveRequest;
import io.nova.demo.dto.Dtos.DeptTreeNode;
import io.nova.demo.service.DeptService;
import java.util.List;

/** 部门管理接口。 */
@Component
public class SysDeptController {

  private final DeptService deptService;

  public SysDeptController(DeptService deptService) {
    this.deptService = deptService;
  }

  public ApiResponse<List<DeptTreeNode>> tree() {
    return ApiResponse.ok(deptService.tree());
  }

  public ApiResponse<Long> create(@Body DeptSaveRequest request) {
    return ApiResponse.ok(deptService.create(request));
  }

  public ApiResponse<Void> update(@PathParam("deptId") String deptId, @Body DeptSaveRequest request) {
    deptService.update(Long.parseLong(deptId), request);
    return ApiResponse.ok();
  }

  public ApiResponse<Void> delete(@PathParam("deptId") String deptId) {
    deptService.delete(Long.parseLong(deptId));
    return ApiResponse.ok();
  }
}
