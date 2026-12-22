package io.nova.demo.dto;

import io.nova.validation.Max;
import io.nova.validation.Min;
import io.nova.validation.NotBlank;
import io.nova.validation.NotNull;
import io.nova.validation.Pattern;
import io.nova.validation.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 与 mini-mall 前端类型一一对应的请求/响应 DTO。 */
public final class Dtos {

  private Dtos() {}

  // ---------- 认证 ----------
  public record LoginRequest(
      @NotBlank(message = "租户编码不能为空") @Size(max = 32) String tenantCode,
      @NotBlank(message = "用户名不能为空") @Size(max = 64) String username,
      @NotBlank(message = "密码不能为空") @Size(max = 128) String password,
      String deviceId, String captchaId, String captchaCode) {}

  public record LoginResponse(String token, String refreshToken, String deviceId,
                              Long userId, Long tenantId, boolean isSuperUser,
                              boolean mustChangePassword, String nickname,
                              List<MenuTreeNode> menuTree, List<String> permCodes) {}

  public record CaptchaView(String captchaId, String image) {}

  public record RefreshTokenRequest(String refreshToken) {}

  public record RefreshTokenResponse(String token, String refreshToken, long expiresIn) {}

  public record ChangePasswordRequest(String oldPassword, String newPassword) {}

  public record PermissionSnapshot(List<MenuTreeNode> menuTree, List<String> permCodes) {}

  public record MenuTreeNode(Long id, Long parentId, String menuName, Integer menuType,
                             String routePath, String icon, String permCode, Integer sortOrder,
                             Integer status, List<MenuTreeNode> children) {}

  // ---------- 用户 ----------
  public record UserSaveRequest(
      @NotBlank(message = "用户名不能为空")
      @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9_]{2,63}$", message = "用户名格式不正确") String username,
      @Size(min = 8, max = 32, message = "密码长度需为8-32位") String password,
      String nickname, String phone, Long deptId, List<Long> roleIds, Integer status) {}

  public record UserView(Long id, String username, String nickname, String phone, Long deptId,
                         String deptName, Integer status, LocalDateTime lockTime,
                         boolean mustChangePassword, LocalDateTime createTime) {}

  public record UserCreateResponse(Long userId, String username, String initialPassword,
                                   boolean mustChangePassword) {}

  public record UserResetPasswordResponse(Long userId, String username, String initialPassword,
                                          boolean mustChangePassword) {}

  // ---------- 角色 ----------
  public record RoleCreateRequest(
      @NotBlank(message = "角色标识不能为空")
      @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9_]{1,63}$", message = "角色标识格式不正确") String roleKey,
      @NotBlank(message = "角色名称不能为空") String roleName,
      @NotNull @Min(1) @Max(5) Integer dataScope,
      List<Long> deptIds, Integer status) {}

  public record RoleView(Long id, String roleKey, String roleName, Integer dataScope,
                         Integer isDefault, Integer status, LocalDateTime createTime) {}

  public record RoleMenuGrantRequest(List<Long> menuIds) {}

  // ---------- 菜单 ----------
  public record MenuSaveRequest(
      @NotNull(message = "上级菜单不能为空") Long parentId,
      @NotBlank(message = "菜单名称不能为空") @Size(max = 64) String menuName,
      @NotNull(message = "菜单类型不能为空") @Min(1) @Max(3) Integer menuType,
      String routePath, String permCode, String icon, Integer sortOrder, Integer status,
      Boolean isPlatform) {}

  // ---------- 部门 ----------
  public record DeptSaveRequest(Long parentId, String deptName, Integer sortOrder, Integer status) {}

  public record DeptTreeNode(Long id, Long parentId, String ancestors, String deptName,
                             Integer sortOrder, Integer status, List<DeptTreeNode> children) {}

  // ---------- 租户 ----------
  public record TenantCreateRequest(String tenantCode, String tenantName, Long packageId,
                                    LocalDateTime expireTime, String adminUsername,
                                    String adminNickname, String adminPassword) {}

  public record TenantCreateResponse(Long tenantId, Long adminUserId, String adminUsername,
                                     String initialPassword, boolean mustChangePassword,
                                     Long defaultRoleId, Long rootDeptId) {}

  public record TenantView(Long id, String tenantCode, String tenantName, Integer status,
                           Long packageId, String packageName, LocalDateTime expireTime,
                           LocalDateTime purgeAt, LocalDateTime createTime) {}

  public record TenantExpireTimeRequest(LocalDateTime expireTime) {}

  public record TenantPackageChangeRequest(Long packageId, LocalDate effectiveDate) {}

  public record PackageChangeView(Long id, LocalDateTime createTime, int triggerType,
                                  String triggerText, Long oldPackageId, String oldPackageName,
                                  Long newPackageId, String newPackageName, LocalDate effectiveDate,
                                  boolean effective, boolean current, List<Long> addedMenuIds,
                                  List<Long> revokedMenuIds) {}

  // ---------- 套餐 ----------
  public record PackageSaveRequest(String packageName, String remark, Integer status) {}

  public record PackageView(Long id, String packageName, String remark, Integer status,
                            Long menuCount, Long tenantCount, LocalDateTime createTime) {}

  public record PackageMenuSaveRequest(List<Long> menuIds) {}

  // ---------- 字典 ----------
  public record DictTypeSaveRequest(String dictType, String dictName) {}

  public record DictTypeView(Long id, String dictType, String dictName, long dataCount,
                             LocalDateTime createTime) {}

  public record DictDataSaveRequest(String dictType, String dictLabel, String dictValue,
                                    Integer sortOrder) {}

  public record DictDataView(Long id, String dictType, String dictLabel, String dictValue,
                             Integer sortOrder) {}

  public record DictItemView(String label, String value) {}

  // ---------- 微信支付配置 ----------
  public record WxPayConfigSaveRequest(Long tenantId, String payMode, String mchId, String subMchId,
                                       String appId, String appSecret, String subAppId,
                                       String subAppSecret, String loginAppSource, String apiV3Key,
                                       String merchantSerialNo, String merchantPrivateKey,
                                       String platformSerialNo, String platformPublicKey,
                                       Integer status, String remark) {}

  public record WxPayConfigView(Long tenantId, String tenantCode, String tenantName,
                                boolean configured, String payMode, String mchId, String subMchId,
                                String appId, String subAppId, String loginAppSource,
                                String merchantSerialNo, String platformSerialNo,
                                boolean appSecretConfigured, boolean subAppSecretConfigured,
                                boolean apiV3KeyConfigured, boolean merchantPrivateKeyConfigured,
                                boolean platformPublicKeyConfigured, Integer status, String remark,
                                LocalDateTime updateTime) {}

  // ---------- 定时任务执行历史 ----------
  public record TaskRunLogView(Long id, String taskName, Integer status, String statusText,
                               LocalDateTime startTime, LocalDateTime endTime, Long durationMs,
                               String errorMsg) {
    public static String text(Integer status) {
      if (status == null) {
        return "未知";
      }
      return status == 2 ? "失败" : "成功";
    }
  }

  public record TaskSummaryView(String taskName, long totalRuns, LocalDateTime lastStartTime,
                                Integer lastStatus, String lastStatusText, Long lastDurationMs) {}

  // ---------- 操作日志 ----------
  public record OperLogView(Long id, Long tenantId, Long userId, String module, String permCode,
                            String method, String requestParams, Integer status, String errorMsg,
                            String ip, String traceId, LocalDateTime createTime) {}
}
