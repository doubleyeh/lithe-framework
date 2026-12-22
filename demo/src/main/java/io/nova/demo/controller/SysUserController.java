package io.nova.demo.controller;

import io.nova.aot.Body;
import io.nova.aot.Component;
import io.nova.aot.PathParam;
import io.nova.aot.QueryParam;
import io.nova.aot.Route;
import io.nova.common.HttpMethod;
import io.nova.demo.common.ApiResponse;
import io.nova.demo.common.PageResult;
import io.nova.demo.dto.Dtos.UserCreateResponse;
import io.nova.demo.dto.Dtos.UserResetPasswordResponse;
import io.nova.demo.dto.Dtos.UserSaveRequest;
import io.nova.demo.dto.Dtos.UserView;
import io.nova.demo.service.UserService;

/** 用户管理接口，与 mini-mall SysUserController 完全一致。 */
@Component
public class SysUserController {

  private final UserService userService;

  public SysUserController(UserService userService) {
    this.userService = userService;
  }

  public ApiResponse<PageResult<UserView>> page(
      @QueryParam("username") String username,
      @QueryParam("deptId") String deptId,
      @QueryParam("status") String status,
      @QueryParam("pageNo") String pageNo,
      @QueryParam("pageSize") String pageSize) {
    Long dept = deptId == null || deptId.isBlank() ? null : Long.valueOf(deptId);
    Integer st = status == null || status.isBlank() ? null : Integer.valueOf(status);
    return ApiResponse.ok(userService.page(username, dept, st,
        parseIntOrDefault(pageNo, 1), parseIntOrDefault(pageSize, 10)));
  }

  public ApiResponse<UserView> detail(@PathParam("userId") String userId) {
    return ApiResponse.ok(userService.detail(parseLong(userId)));
  }

  public ApiResponse<UserCreateResponse> create(@Body UserSaveRequest request) {
    io.nova.demo.dto.UserSaveRequestValidator.validate(request);
    return ApiResponse.ok(userService.create(request));
  }

  public ApiResponse<Void> update(@PathParam("userId") String userId, @Body UserSaveRequest request) {
    io.nova.demo.dto.UserSaveRequestValidator.validate(request);
    userService.update(parseLong(userId), request);
    return ApiResponse.ok();
  }

  public ApiResponse<Void> delete(@PathParam("userId") String userId) {
    userService.delete(parseLong(userId));
    return ApiResponse.ok();
  }

  public ApiResponse<Void> changeStatus(@PathParam("userId") String userId,
                                        @QueryParam("status") String status) {
    userService.changeStatus(parseLong(userId), parseInt(status));
    return ApiResponse.ok();
  }

  public ApiResponse<UserResetPasswordResponse> resetPassword(@PathParam("userId") String userId) {
    return ApiResponse.ok(userService.resetPassword(parseLong(userId)));
  }

  public ApiResponse<Void> unlock(@PathParam("userId") String userId) {
    userService.unlock(parseLong(userId));
    return ApiResponse.ok();
  }

  static long parseLong(String value) {
    return value == null || value.isBlank() ? 0L : Long.parseLong(value);
  }

  static int parseInt(String value) {
    return value == null || value.isBlank() ? 0 : Integer.parseInt(value);
  }

  static int parseIntOrDefault(String value, int defaultValue) {
    return value == null || value.isBlank() ? defaultValue : Integer.parseInt(value);
  }
}
