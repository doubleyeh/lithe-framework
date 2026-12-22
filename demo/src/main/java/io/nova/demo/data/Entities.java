package io.nova.demo.data;

import io.nova.data.ResultRow;
import java.time.LocalDateTime;

/** 与 mini-mall 现有表一一对应的只读映射，不修改任何表结构。 */
public final class Entities {

  private Entities() {}

  public record SysUser(
      long id, long tenantId, Long deptId, String username, String password, String nickname,
      String phone, int status, int isSuper, int mustChangePassword, LocalDateTime pwdUpdateTime,
      LocalDateTime lockTime, int loginFailCount, LocalDateTime createTime) {

    public static SysUser map(ResultRow r) {
      return new SysUser(
          r.getLong("id"), r.getLong("tenant_id"), r.getLong("dept_id"),
          r.getString("username"), r.getString("password"), r.getString("nickname"),
          r.getString("phone"), nz(r.getInteger("status")), nz(r.getInteger("is_super")),
          nz(r.getInteger("must_change_password")), r.getLocalDateTime("pwd_update_time"),
          r.getLocalDateTime("lock_time"), nz(r.getInteger("login_fail_count")),
          r.getLocalDateTime("create_time"));
    }
  }

  public record SysRole(
      long id, long tenantId, String roleKey, String roleName, int dataScope, int isDefault,
      int status, LocalDateTime createTime) {

    public static SysRole map(ResultRow r) {
      return new SysRole(
          r.getLong("id"), r.getLong("tenant_id"), r.getString("role_key"),
          r.getString("role_name"), nz(r.getInteger("data_scope")), nz(r.getInteger("is_default")),
          nz(r.getInteger("status")), r.getLocalDateTime("create_time"));
    }
  }

  public record SysMenu(
      long id, long parentId, String menuName, int menuType, String routePath, String permCode,
      String icon, int isPlatform, int sortOrder, int status) {

    public static SysMenu map(ResultRow r) {
      return new SysMenu(
          r.getLong("id"), r.getLong("parent_id"), r.getString("menu_name"),
          nz(r.getInteger("menu_type")), r.getString("route_path"), r.getString("perm_code"),
          r.getString("icon"), nz(r.getInteger("is_platform")), nz(r.getInteger("sort_order")),
          nz(r.getInteger("status")));
    }
  }

  public record SysDept(
      long id, long tenantId, long parentId, String ancestors, String deptName, int sortOrder,
      int status) {

    public static SysDept map(ResultRow r) {
      return new SysDept(
          r.getLong("id"), r.getLong("tenant_id"), r.getLong("parent_id"),
          r.getString("ancestors"), r.getString("dept_name"), nz(r.getInteger("sort_order")),
          nz(r.getInteger("status")));
    }
  }

  public record SysTenant(
      long id, String tenantCode, String tenantName, int status, Long packageId,
      LocalDateTime expireTime, LocalDateTime purgeAt) {

    public static SysTenant map(ResultRow r) {
      return new SysTenant(
          r.getLong("id"), r.getString("tenant_code"), r.getString("tenant_name"),
          nz(r.getInteger("status")), r.getLong("package_id"), r.getLocalDateTime("expire_time"),
          r.getLocalDateTime("purge_at"));
    }
  }

  public record SysWxPayConfig(
      long id, long tenantId, String payMode, String mchId, String subMchId, String appId,
      String appSecretEnc, String subAppId, String subAppSecretEnc, String loginAppSource,
      String apiV3KeyEnc, String merchantSerialNo, String merchantPrivateKeyEnc,
      String platformSerialNo, String platformPublicKeyEnc, int status, String remark,
      LocalDateTime updateTime) {

    public static SysWxPayConfig map(ResultRow r) {
      return new SysWxPayConfig(
          r.getLong("id"), r.getLong("tenant_id"), r.getString("pay_mode"),
          r.getString("mch_id"), r.getString("sub_mch_id"), r.getString("app_id"),
          r.getString("app_secret_enc"), r.getString("sub_app_id"),
          r.getString("sub_app_secret_enc"), r.getString("login_app_source"),
          r.getString("api_v3_key_enc"), r.getString("merchant_serial_no"),
          r.getString("merchant_private_key_enc"), r.getString("platform_serial_no"),
          r.getString("platform_public_key_enc"), nz(r.getInteger("status")),
          r.getString("remark"), r.getLocalDateTime("update_time"));
    }
  }

  public record SysPackage(
      long id, String packageName, String remark, int status) {

    public static SysPackage map(ResultRow r) {
      return new SysPackage(
          r.getLong("id"), r.getString("package_name"), r.getString("remark"),
          nz(r.getInteger("status")));
    }
  }

  public static int nz(Integer value) {
    return value == null ? 0 : value;
  }
}
