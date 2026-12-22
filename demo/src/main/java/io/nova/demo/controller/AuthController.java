package io.nova.demo.controller;

import io.nova.aot.Body;
import io.nova.aot.Component;
import io.nova.aot.Route;
import io.nova.common.HttpMethod;
import io.nova.demo.common.ApiResponse;
import io.nova.demo.dto.Dtos.CaptchaView;
import io.nova.demo.dto.Dtos.ChangePasswordRequest;
import io.nova.demo.dto.Dtos.LoginRequest;
import io.nova.demo.dto.Dtos.LoginResponse;
import io.nova.demo.dto.Dtos.PermissionSnapshot;
import io.nova.demo.dto.Dtos.RefreshTokenRequest;
import io.nova.demo.dto.Dtos.RefreshTokenResponse;
import io.nova.demo.service.AuthService;

/** 认证接口，与 mini-mall AuthController 完全一致。 */
@Component
public class AuthController {

  private final AuthService authService;

  public AuthController(AuthService authService) {
    this.authService = authService;
  }

  public ApiResponse<LoginResponse> login(@Body LoginRequest request) {
    io.nova.demo.dto.LoginRequestValidator.validate(request);
    return ApiResponse.ok(authService.login(request));
  }

  public ApiResponse<CaptchaView> captcha() {
    return ApiResponse.ok(authService.captcha());
  }

  public ApiResponse<RefreshTokenResponse> refresh(@Body RefreshTokenRequest request) {
    return ApiResponse.ok(authService.refresh(request));
  }

  public ApiResponse<Void> logout() {
    authService.logout();
    return ApiResponse.ok();
  }

  public ApiResponse<Void> changePassword(@Body ChangePasswordRequest request) {
    authService.changePassword(request);
    return ApiResponse.ok();
  }

  public ApiResponse<PermissionSnapshot> permissions() {
    return ApiResponse.ok(authService.currentPermissions());
  }
}
