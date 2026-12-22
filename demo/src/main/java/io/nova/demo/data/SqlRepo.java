package io.nova.demo.data;

import io.nova.aot.Component;
import io.nova.data.DataAccess;
import io.nova.data.ResultRow;
import io.nova.data.starter.NovaData;
import io.nova.demo.common.PageResult;
import io.nova.demo.data.Entities.SysDept;
import io.nova.demo.data.Entities.SysMenu;
import io.nova.demo.data.Entities.SysPackage;
import io.nova.demo.data.Entities.SysRole;
import io.nova.demo.data.Entities.SysTenant;
import io.nova.demo.data.Entities.SysUser;
import io.nova.demo.data.Entities.SysWxPayConfig;
import io.nova.demo.dto.Dtos.DictDataView;
import io.nova.demo.dto.Dtos.DictItemView;
import io.nova.demo.dto.Dtos.DictTypeView;
import io.nova.demo.dto.Dtos.OperLogView;
import io.nova.demo.dto.Dtos.RoleView;
import io.nova.demo.dto.Dtos.TaskRunLogView;
import io.nova.demo.dto.Dtos.UserView;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** 所有 SQL 集中在仓储层；只读/写入存量表，不改表结构。 */
@Component
public class SqlRepo {

  private final DataAccess db;

  public SqlRepo(NovaData novaData) {
    this.db = novaData.dataAccess();
  }

  public void verifySchema() {
    db.queryForLong("SELECT COUNT(*) FROM sys_user");
  }

  public DataAccess db() {
    return db;
  }

  // ---------------- 用户 ----------------

  public Optional<SysUser> userById(long id) {
    return db.queryOne("SELECT * FROM sys_user WHERE id = ?", SysUser::map, id);
  }

  public Optional<SysUser> userByUsername(long tenantId, String username) {
    return db.queryOne("SELECT * FROM sys_user WHERE tenant_id = ? AND username = ?",
        SysUser::map, tenantId, username);
  }

  public PageResult<UserView> pageUsers(long tenantId, boolean allTenants, String username,
                                        Long deptId, Integer status, Set<Long> visibleDeptIds,
                                        boolean selfOnly, long selfId, int pageNo, int pageSize) {
    StringBuilder where = new StringBuilder(" WHERE 1=1 ");
    List<Object> args = new ArrayList<>();
    if (!allTenants) {
      where.append(" AND u.tenant_id = ? ");
      args.add(tenantId);
    }
    if (username != null && !username.isBlank()) {
      where.append(" AND u.username LIKE ? ");
      args.add("%" + username + "%");
    }
    if (deptId != null) {
      where.append(" AND u.dept_id = ? ");
      args.add(deptId);
    }
    if (status != null) {
      where.append(" AND u.status = ? ");
      args.add(status);
    }
    if (selfOnly) {
      where.append(" AND u.id = ? ");
      args.add(selfId);
    } else if (visibleDeptIds != null) {
      if (visibleDeptIds.isEmpty()) {
        where.append(" AND 1=0 ");
      } else {
        String marks = visibleDeptIds.stream().map(x -> "?").collect(Collectors.joining(","));
        where.append(" AND u.dept_id IN (").append(marks).append(") ");
        args.addAll(visibleDeptIds);
      }
    }
    String base = " FROM sys_user u LEFT JOIN sys_dept d ON u.dept_id = d.id " + where;
    long total = db.queryForLong("SELECT COUNT(*)" + base, args.toArray());
    String sql = "SELECT u.*, d.dept_name AS dept_name" + base
        + " ORDER BY u.create_time DESC LIMIT ? OFFSET ?";
    List<Object> pageArgs = new ArrayList<>(args);
    pageArgs.add(pageSize);
    pageArgs.add((long) (pageNo - 1) * pageSize);
    List<UserView> list = db.query(sql, r -> new UserView(
        r.getLong("id"), r.getString("username"), r.getString("nickname"),
        maskPhone(r.getString("phone")), r.getLong("dept_id"), r.getString("dept_name"),
        r.getInteger("status"), r.getLocalDateTime("lock_time"),
        r.getInteger("must_change_password") != null && r.getInteger("must_change_password") == 1,
        r.getLocalDateTime("create_time")), pageArgs.toArray());
    return PageResult.of(total, list);
  }

  public Optional<UserView> userView(long tenantId, boolean allTenants, long userId) {
    String sql = "SELECT u.*, d.dept_name AS dept_name FROM sys_user u "
        + "LEFT JOIN sys_dept d ON u.dept_id = d.id WHERE u.id = ?";
    List<Object> args = new ArrayList<>();
    args.add(userId);
    if (!allTenants) {
      sql += " AND u.tenant_id = ?";
      args.add(tenantId);
    }
    return db.queryOne(sql, r -> new UserView(
        r.getLong("id"), r.getString("username"), r.getString("nickname"),
        maskPhone(r.getString("phone")), r.getLong("dept_id"), r.getString("dept_name"),
        r.getInteger("status"), r.getLocalDateTime("lock_time"),
        r.getInteger("must_change_password") != null && r.getInteger("must_change_password") == 1,
        r.getLocalDateTime("create_time")), args.toArray());
  }

  public long insertUser(long tenantId, Long deptId, String username, String hashedPassword,
                         String nickname, String phone, int status, int mustChange,
                         LocalDateTime pwdUpdateTime, long operatorId) {
    long id = io.nova.demo.support.Ids.next();
    db.update("INSERT INTO sys_user (id, tenant_id, dept_id, username, password, nickname, phone, "
            + "status, is_super, must_change_password, pwd_update_time, create_by, update_by) "
            + "VALUES (?,?,?,?,?,?,?,?,0,?,?,?,?)",
        id, tenantId, deptId, username, hashedPassword, nickname, phone, status, mustChange,
        pwdUpdateTime, operatorId, operatorId);
    return id;
  }

  public void updateUser(long userId, Long deptId, String nickname, String phone, Integer status) {
    db.update("UPDATE sys_user SET dept_id=?, nickname=?, phone=?, status=? WHERE id=?",
        deptId, nickname, phone, status, userId);
  }

  public void deleteUser(long userId) {
    db.update("DELETE FROM sys_user_role WHERE user_id=?", userId);
    db.update("DELETE FROM sys_password_history WHERE user_id=?", userId);
    db.update("DELETE FROM sys_user WHERE id=?", userId);
  }

  public void setUserStatus(long userId, int status) {
    db.update("UPDATE sys_user SET status=? WHERE id=?", status, userId);
  }

  public void setUserPassword(long userId, String hash, int mustChange, LocalDateTime pwdTime) {
    db.update("UPDATE sys_user SET password=?, must_change_password=?, pwd_update_time=?, "
        + "login_fail_count=0, lock_time=NULL WHERE id=?", hash, mustChange, pwdTime, userId);
  }

  public void unlockUser(long userId) {
    db.update("UPDATE sys_user SET lock_time=NULL, login_fail_count=0 WHERE id=?", userId);
  }

  public void recordLoginFailure(long userId, int failCount, LocalDateTime lockTime) {
    db.update("UPDATE sys_user SET login_fail_count=?, lock_time=? WHERE id=?",
        failCount, lockTime, userId);
  }

  public List<Long> roleIdsOfUser(long userId) {
    return db.query("SELECT role_id FROM sys_user_role WHERE user_id=?",
        r -> r.getLong("role_id"), userId);
  }

  public void replaceUserRoles(long userId, Collection<Long> roleIds) {
    db.update("DELETE FROM sys_user_role WHERE user_id=?", userId);
    for (Long roleId : roleIds) {
      db.update("INSERT INTO sys_user_role (user_id, role_id) VALUES (?,?)", userId, roleId);
    }
  }

  // ---------------- 角色 ----------------

  public Optional<SysRole> roleById(long id) {
    return db.queryOne("SELECT * FROM sys_role WHERE id=?", SysRole::map, id);
  }

  public Optional<SysRole> roleByKey(long tenantId, String roleKey) {
    return db.queryOne("SELECT * FROM sys_role WHERE tenant_id=? AND role_key=?",
        SysRole::map, tenantId, roleKey);
  }

  public PageResult<RoleView> pageRoles(long tenantId, String roleName, Integer status,
                                        int pageNo, int pageSize) {
    StringBuilder where = new StringBuilder(" WHERE tenant_id=? ");
    List<Object> args = new ArrayList<>();
    args.add(tenantId);
    if (roleName != null && !roleName.isBlank()) {
      where.append(" AND role_name LIKE ? ");
      args.add("%" + roleName + "%");
    }
    if (status != null) {
      where.append(" AND status=? ");
      args.add(status);
    }
    long total = db.queryForLong("SELECT COUNT(*) FROM sys_role" + where, args.toArray());
    List<Object> pageArgs = new ArrayList<>(args);
    pageArgs.add(pageSize);
    pageArgs.add((long) (pageNo - 1) * pageSize);
    List<RoleView> list = db.query(
        "SELECT * FROM sys_role" + where + " ORDER BY create_time DESC LIMIT ? OFFSET ?",
        r -> new RoleView(r.getLong("id"), r.getString("role_key"), r.getString("role_name"),
            r.getInteger("data_scope"), r.getInteger("is_default"), r.getInteger("status"),
            r.getLocalDateTime("create_time")), pageArgs.toArray());
    return PageResult.of(total, list);
  }

  public long insertRole(long tenantId, String roleKey, String roleName, int dataScope,
                         int status, long operatorId) {
    long id = io.nova.demo.support.Ids.next();
    db.update("INSERT INTO sys_role (id, tenant_id, role_key, role_name, data_scope, status, "
        + "create_by, update_by) VALUES (?,?,?,?,?,?,?,?)",
        id, tenantId, roleKey, roleName, dataScope, status, operatorId, operatorId);
    return id;
  }

  public void updateRole(long roleId, String roleKey, String roleName, int dataScope) {
    db.update("UPDATE sys_role SET role_key=?, role_name=?, data_scope=? WHERE id=?",
        roleKey, roleName, dataScope, roleId);
  }

  public void setRoleStatus(long roleId, int status) {
    db.update("UPDATE sys_role SET status=? WHERE id=?", status, roleId);
  }

  public void deleteRole(long roleId) {
    db.update("DELETE FROM sys_role_menu WHERE role_id=?", roleId);
    db.update("DELETE FROM sys_role_dept WHERE role_id=?", roleId);
    db.update("DELETE FROM sys_user_role WHERE role_id=?", roleId);
    db.update("DELETE FROM sys_role WHERE id=?", roleId);
  }

  public void replaceRoleDepts(long roleId, Collection<Long> deptIds) {
    db.update("DELETE FROM sys_role_dept WHERE role_id=?", roleId);
    for (Long deptId : deptIds) {
      db.update("INSERT INTO sys_role_dept (role_id, dept_id) VALUES (?,?)", roleId, deptId);
    }
  }

  public List<Long> menuIdsOfRole(long roleId) {
    return db.query("SELECT menu_id FROM sys_role_menu WHERE role_id=?",
        r -> r.getLong("menu_id"), roleId);
  }

  public void replaceRoleMenus(long roleId, Collection<Long> menuIds) {
    db.update("DELETE FROM sys_role_menu WHERE role_id=?", roleId);
    for (Long menuId : menuIds) {
      db.update("INSERT INTO sys_role_menu (role_id, menu_id) VALUES (?,?)", roleId, menuId);
    }
  }

  public List<Long> customDeptIdsOfUser(long userId) {
    return db.query("SELECT DISTINCT rd.dept_id FROM sys_role_dept rd "
        + "JOIN sys_user_role ur ON ur.role_id = rd.role_id WHERE ur.user_id=?",
        r -> r.getLong("dept_id"), userId);
  }

  // ---------------- 菜单 ----------------

  public List<SysMenu> allMenus(Integer status, Integer menuType) {
    StringBuilder sql = new StringBuilder("SELECT * FROM sys_menu WHERE 1=1 ");
    List<Object> args = new ArrayList<>();
    if (status != null) {
      sql.append(" AND status=? ");
      args.add(status);
    }
    if (menuType != null) {
      sql.append(" AND menu_type=? ");
      args.add(menuType);
    }
    sql.append(" ORDER BY parent_id, sort_order, id");
    return db.query(sql.toString(), SysMenu::map, args.toArray());
  }

  public Optional<SysMenu> menuById(long id) {
    return db.queryOne("SELECT * FROM sys_menu WHERE id=?", SysMenu::map, id);
  }

  public List<SysMenu> menusByIds(Collection<Long> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    String marks = ids.stream().map(x -> "?").collect(Collectors.joining(","));
    return db.query("SELECT * FROM sys_menu WHERE id IN (" + marks + ")", SysMenu::map,
        ids.toArray());
  }

  public long insertMenu(long parentId, String menuName, int menuType, String routePath,
                         String permCode, String icon, int isPlatform, int sortOrder, int status,
                         long operatorId) {
    long id = io.nova.demo.support.Ids.next();
    db.update("INSERT INTO sys_menu (id, parent_id, menu_name, menu_type, route_path, perm_code, "
            + "icon, is_platform, sort_order, status, create_by, update_by) "
            + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
        id, parentId, menuName, menuType, routePath, permCode, icon, isPlatform, sortOrder,
        status, operatorId, operatorId);
    return id;
  }

  public void updateMenu(long menuId, long parentId, String menuName, int menuType,
                         String routePath, String permCode, String icon, int sortOrder,
                         int isPlatform, int status) {
    db.update("UPDATE sys_menu SET parent_id=?, menu_name=?, menu_type=?, route_path=?, "
        + "perm_code=?, icon=?, sort_order=?, is_platform=?, status=? WHERE id=?",
        parentId, menuName, menuType, routePath, permCode, icon, sortOrder, isPlatform, status,
        menuId);
  }

  public void deleteMenu(long menuId) {
    db.update("DELETE FROM sys_role_menu WHERE menu_id=?", menuId);
    db.update("DELETE FROM sys_package_menu WHERE menu_id=?", menuId);
    db.update("DELETE FROM sys_menu WHERE id=?", menuId);
  }

  public List<Long> grantableMenuIds(long tenantId) {
    Long packageId = db.queryOne("SELECT package_id FROM tenant WHERE id=?",
        r -> r.getLong("package_id"), tenantId).orElse(null);
    if (packageId == null) {
      return db.query("SELECT id FROM sys_menu WHERE is_platform=0", r -> r.getLong("id"));
    }
    return db.query("SELECT m.id FROM sys_menu m JOIN sys_package_menu pm ON pm.menu_id=m.id "
        + "WHERE pm.package_id=? AND m.is_platform=0", r -> r.getLong("id"), packageId);
  }

  public boolean menuInPackage(long tenantId, long menuId) {
    Long packageId = db.queryOne("SELECT package_id FROM tenant WHERE id=?",
        r -> r.getLong("package_id"), tenantId).orElse(null);
    if (packageId == null) {
      return db.queryForLong(
          "SELECT COUNT(*) FROM sys_menu WHERE id=? AND is_platform=0", menuId) > 0;
    }
    return db.queryForLong("SELECT COUNT(*) FROM sys_package_menu WHERE package_id=? AND menu_id=?",
        packageId, menuId) > 0;
  }

  public List<String> permCodesOfUser(long userId) {
    return db.query("SELECT DISTINCT m.perm_code FROM sys_user_role ur "
            + "JOIN sys_role_menu rm ON rm.role_id = ur.role_id "
            + "JOIN sys_menu m ON m.id = rm.menu_id "
            + "JOIN sys_role r ON r.id = ur.role_id "
            + "WHERE ur.user_id=? AND m.perm_code IS NOT NULL AND m.perm_code<>'' AND r.status=1",
        r -> r.getString("perm_code"), userId);
  }

  public List<SysMenu> navMenusOfUser(long userId) {
    return db.query("SELECT DISTINCT m.* FROM sys_user_role ur "
            + "JOIN sys_role_menu rm ON rm.role_id = ur.role_id "
            + "JOIN sys_menu m ON m.id = rm.menu_id "
            + "JOIN sys_role r ON r.id = ur.role_id "
            + "WHERE ur.user_id=? AND m.menu_type IN (1,2) AND m.status=1 AND r.status=1 "
            + "ORDER BY m.parent_id, m.sort_order, m.id",
        SysMenu::map, userId);
  }

  // ---------------- 部门 ----------------

  public List<SysDept> deptTree(long tenantId) {
    return db.query("SELECT * FROM sys_dept WHERE tenant_id=? ORDER BY parent_id, sort_order, id",
        SysDept::map, tenantId);
  }

  public Optional<SysDept> deptById(long deptId) {
    return db.queryOne("SELECT * FROM sys_dept WHERE id=?", SysDept::map, deptId);
  }

  public long insertDept(long tenantId, long parentId, String ancestors, String deptName,
                         int sortOrder, int status) {
    long id = io.nova.demo.support.Ids.next();
    db.update("INSERT INTO sys_dept (id, tenant_id, parent_id, ancestors, dept_name, sort_order, status) "
        + "VALUES (?,?,?,?,?,?,?)", id, tenantId, parentId, ancestors, deptName, sortOrder, status);
    return id;
  }

  public void updateDept(long deptId, long parentId, String ancestors, String deptName,
                         int sortOrder, int status) {
    db.update("UPDATE sys_dept SET parent_id=?, ancestors=?, dept_name=?, sort_order=?, status=? WHERE id=?",
        parentId, ancestors, deptName, sortOrder, status, deptId);
  }

  public void deleteDept(long deptId) {
    db.update("DELETE FROM sys_dept WHERE id=?", deptId);
  }

  public long countUsersInDept(long deptId) {
    return db.queryForLong("SELECT COUNT(*) FROM sys_user WHERE dept_id=?", deptId);
  }

  public Set<Long> descendantDeptIds(long tenantId, long deptId) {
    SysDept dept = deptById(deptId).orElse(null);
    if (dept == null) {
      return Set.of();
    }
    String prefix = dept.ancestors().isEmpty() ? String.valueOf(deptId) : dept.ancestors() + "," + deptId;
    List<Long> ids = new ArrayList<>();
    ids.add(deptId);
    ids.addAll(db.query("SELECT id FROM sys_dept WHERE tenant_id=? AND ancestors LIKE ?",
        r -> r.getLong("id"), tenantId, prefix + "%"));
    return new LinkedHashSet<>(ids);
  }

  // ---------------- 租户 ----------------

  public Optional<SysTenant> tenantByCode(String code) {
    return db.queryOne("SELECT * FROM tenant WHERE tenant_code=?", SysTenant::map, code);
  }

  public Optional<SysTenant> tenantById(long id) {
    return db.queryOne("SELECT * FROM tenant WHERE id=?", SysTenant::map, id);
  }

  public PageResult<io.nova.demo.dto.Dtos.TenantView> pageTenants(String tenantCode, Integer status,
                                                                  int pageNo, int pageSize) {
    StringBuilder where = new StringBuilder(" WHERE 1=1 ");
    List<Object> args = new ArrayList<>();
    if (tenantCode != null && !tenantCode.isBlank()) {
      where.append(" AND t.tenant_code LIKE ? ");
      args.add("%" + tenantCode + "%");
    }
    if (status != null) {
      where.append(" AND t.status=? ");
      args.add(status);
    }
    String base = " FROM tenant t LEFT JOIN sys_package p ON t.package_id=p.id " + where;
    long total = db.queryForLong("SELECT COUNT(*)" + base, args.toArray());
    List<Object> pageArgs = new ArrayList<>(args);
    pageArgs.add(pageSize);
    pageArgs.add((long) (pageNo - 1) * pageSize);
    List<io.nova.demo.dto.Dtos.TenantView> list = db.query(
        "SELECT t.*, p.package_name AS package_name" + base + " ORDER BY t.id DESC LIMIT ? OFFSET ?",
        r -> new io.nova.demo.dto.Dtos.TenantView(
            r.getLong("id"), r.getString("tenant_code"), r.getString("tenant_name"),
            r.getInteger("status"), r.getLong("package_id"), r.getString("package_name"),
            r.getLocalDateTime("expire_time"), r.getLocalDateTime("purge_at"),
            r.getLocalDateTime("create_time")), pageArgs.toArray());
    return PageResult.of(total, list);
  }

  public long insertTenant(String code, String name, long packageId, LocalDateTime expireTime) {
    long id = io.nova.demo.support.Ids.next();
    db.update("INSERT INTO tenant (id, tenant_code, tenant_name, status, package_id, expire_time) "
        + "VALUES (?,?,?,1,?,?)", id, code, name, packageId, expireTime);
    return id;
  }

  public void setTenantStatus(long tenantId, int status) {
    db.update("UPDATE tenant SET status=? WHERE id=?", status, tenantId);
  }

  public void setTenantExpireTime(long tenantId, LocalDateTime expireTime) {
    db.update("UPDATE tenant SET expire_time=? WHERE id=?", expireTime, tenantId);
  }

  public void setTenantPackage(long tenantId, long packageId) {
    db.update("UPDATE tenant SET package_id=? WHERE id=?", packageId, tenantId);
  }

  public void setTenantPurgeAt(long tenantId, LocalDateTime purgeAt) {
    db.update("UPDATE tenant SET purge_at=? WHERE id=?", purgeAt, tenantId);
  }

  // ---------------- 微信支付配置 ----------------

  public Optional<SysWxPayConfig> wxPayConfigByTenant(long tenantId) {
    return db.queryOne("SELECT * FROM sys_wx_pay_config WHERE tenant_id=?",
        SysWxPayConfig::map, tenantId);
  }

  public List<SysWxPayConfig> wxPayConfigsByTenants(Collection<Long> tenantIds) {
    if (tenantIds.isEmpty()) {
      return List.of();
    }
    String marks = tenantIds.stream().map(x -> "?").collect(Collectors.joining(","));
    return db.query("SELECT * FROM sys_wx_pay_config WHERE tenant_id IN (" + marks + ")",
        SysWxPayConfig::map, tenantIds.toArray());
  }

  public long insertWxPayConfig(long tenantId, String payMode, String mchId, String subMchId,
                                String appId, String appSecretEnc, String subAppId,
                                String subAppSecretEnc, String loginAppSource, String apiV3KeyEnc,
                                String merchantSerialNo, String merchantPrivateKeyEnc,
                                String platformSerialNo, String platformPublicKeyEnc, int status,
                                String remark) {
    long id = io.nova.demo.support.Ids.next();
    db.update("INSERT INTO sys_wx_pay_config (id, tenant_id, pay_mode, mch_id, sub_mch_id, app_id, "
            + "app_secret_enc, sub_app_id, sub_app_secret_enc, login_app_source, api_v3_key_enc, "
            + "merchant_serial_no, merchant_private_key_enc, platform_serial_no, "
            + "platform_public_key_enc, status, remark) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        id, tenantId, payMode, mchId, subMchId, appId, appSecretEnc, subAppId, subAppSecretEnc,
        loginAppSource, apiV3KeyEnc, merchantSerialNo, merchantPrivateKeyEnc, platformSerialNo,
        platformPublicKeyEnc, status, remark);
    return id;
  }

  public void updateWxPayConfig(long id, String payMode, String mchId, String subMchId,
                                String appId, String appSecretEnc, String subAppId,
                                String subAppSecretEnc, String loginAppSource, String apiV3KeyEnc,
                                String merchantSerialNo, String merchantPrivateKeyEnc,
                                String platformSerialNo, String platformPublicKeyEnc, int status,
                                String remark) {
    db.update("UPDATE sys_wx_pay_config SET pay_mode=?, mch_id=?, sub_mch_id=?, app_id=?, "
            + "app_secret_enc=?, sub_app_id=?, sub_app_secret_enc=?, login_app_source=?, "
            + "api_v3_key_enc=?, merchant_serial_no=?, merchant_private_key_enc=?, "
            + "platform_serial_no=?, platform_public_key_enc=?, status=?, remark=? WHERE id=?",
        payMode, mchId, subMchId, appId, appSecretEnc, subAppId, subAppSecretEnc,
        loginAppSource, apiV3KeyEnc, merchantSerialNo, merchantPrivateKeyEnc, platformSerialNo,
        platformPublicKeyEnc, status, remark, id);
  }

  public void setWxPayConfigStatus(long id, int status) {
    db.update("UPDATE sys_wx_pay_config SET status=? WHERE id=?", status, id);
  }

  // ---------------- 定时任务执行历史 ----------------

  public PageResult<TaskRunLogView> pageTaskRunLogs(String taskName, Integer status, int pageNo,
                                                    int pageSize) {
    StringBuilder where = new StringBuilder(" WHERE 1=1 ");
    List<Object> args = new ArrayList<>();
    if (taskName != null && !taskName.isBlank()) {
      where.append(" AND task_name=? ");
      args.add(taskName.trim());
    }
    if (status != null) {
      where.append(" AND status=? ");
      args.add(status);
    }
    long total = db.queryForLong("SELECT COUNT(*) FROM sys_task_run_log" + where, args.toArray());
    List<Object> pageArgs = new ArrayList<>(args);
    pageArgs.add(pageSize);
    pageArgs.add((long) (pageNo - 1) * pageSize);
    List<TaskRunLogView> list = db.query(
        "SELECT * FROM sys_task_run_log" + where
            + " ORDER BY start_time DESC, id DESC LIMIT ? OFFSET ?",
        r -> new TaskRunLogView(r.getLong("id"), r.getString("task_name"),
            r.getInteger("status"), TaskRunLogView.text(r.getInteger("status")),
            r.getLocalDateTime("start_time"), r.getLocalDateTime("end_time"),
            r.getLong("duration_ms"), r.getString("error_msg")), pageArgs.toArray());
    return PageResult.of(total, list);
  }

  public List<String> distinctTaskNames() {
    return db.query("SELECT DISTINCT task_name FROM sys_task_run_log ORDER BY task_name ASC",
        r -> r.getString("task_name"));
  }

  public void insertTaskRunLog(String taskName, int status, LocalDateTime startTime,
                               LocalDateTime endTime, long durationMs, String errorMsg) {
    db.update("INSERT INTO sys_task_run_log (id, task_name, status, start_time, end_time, "
            + "duration_ms, error_msg) VALUES (?,?,?,?,?,?,?)",
        io.nova.demo.support.Ids.next(), taskName, status, startTime, endTime, durationMs,
        errorMsg);
  }

  public List<io.nova.demo.dto.Dtos.PackageChangeView> packageChanges(long tenantId) {
    return db.query("SELECT * FROM sys_tenant_package_change WHERE tenant_id=? ORDER BY id DESC",
        r -> new io.nova.demo.dto.Dtos.PackageChangeView(
            r.getLong("id"), r.getLocalDateTime("create_time"), r.getInteger("trigger_type"),
            switch (r.getInteger("trigger_type")) {
              case 2 -> "平台修改套餐菜单";
              case 3 -> "预约到点自动生效";
              default -> "租户换套餐";
            },
            r.getLong("old_package_id"), null, r.getLong("new_package_id"), null,
            r.getLocalDate("effective_date"),
            !r.getLocalDate("effective_date").isAfter(java.time.LocalDate.now()), false,
            List.of(), List.of()), tenantId);
  }

  public void insertPackageChange(long tenantId, int triggerType, Long oldPackageId,
                                  long newPackageId, java.time.LocalDate effectiveDate,
                                  String added, String revoked) {
    db.update("INSERT INTO sys_tenant_package_change (id, tenant_id, trigger_type, old_package_id, "
            + "new_package_id, effective_date, added_menu_ids, revoked_menu_ids) "
            + "VALUES (?,?,?,?,?,?,?,?)",
        io.nova.demo.support.Ids.next(), tenantId, triggerType, oldPackageId, newPackageId,
        effectiveDate, added, revoked);
  }

  // ---------------- 套餐 ----------------

  public Optional<SysPackage> packageById(long id) {
    return db.queryOne("SELECT * FROM sys_package WHERE id=?", SysPackage::map, id);
  }

  public PageResult<io.nova.demo.dto.Dtos.PackageView> pagePackages(int pageNo, int pageSize) {
    long total = db.queryForLong("SELECT COUNT(*) FROM sys_package");
    List<io.nova.demo.dto.Dtos.PackageView> list = db.query(
        "SELECT p.*, (SELECT COUNT(*) FROM sys_package_menu pm WHERE pm.package_id=p.id) "
        + "AS menu_count, (SELECT COUNT(*) FROM tenant t WHERE t.package_id=p.id) AS tenant_count "
        + "FROM sys_package p ORDER BY p.id LIMIT ? OFFSET ?",
        r -> new io.nova.demo.dto.Dtos.PackageView(
            r.getLong("id"), r.getString("package_name"), r.getString("remark"),
            r.getInteger("status"), r.getLong("menu_count"), r.getLong("tenant_count"), null),
        pageSize, (long) (pageNo - 1) * pageSize);
    return PageResult.of(total, list);
  }

  public long insertPackage(String name, String remark, int status) {
    long id = io.nova.demo.support.Ids.next();
    db.update("INSERT INTO sys_package (id, package_name, remark, status) VALUES (?,?,?,?)",
        id, name, remark, status);
    return id;
  }

  public void updatePackage(long packageId, String name, String remark, int status) {
    db.update("UPDATE sys_package SET package_name=?, remark=?, status=? WHERE id=?",
        name, remark, status, packageId);
  }

  public void setPackageStatus(long packageId, int status) {
    db.update("UPDATE sys_package SET status=? WHERE id=?", status, packageId);
  }

  public List<Long> packageMenuIds(long packageId) {
    return db.query("SELECT menu_id FROM sys_package_menu WHERE package_id=?",
        r -> r.getLong("menu_id"), packageId);
  }

  public void replacePackageMenus(long packageId, Collection<Long> menuIds) {
    db.update("DELETE FROM sys_package_menu WHERE package_id=?", packageId);
    for (Long menuId : menuIds) {
      db.update("INSERT INTO sys_package_menu (package_id, menu_id) VALUES (?,?)", packageId, menuId);
    }
  }

  // ---------------- 字典 ----------------

  public PageResult<DictTypeView> pageDictTypes(String dictType, String dictName,
                                                int pageNo, int pageSize) {
    StringBuilder where = new StringBuilder(" WHERE 1=1 ");
    List<Object> args = new ArrayList<>();
    if (dictType != null && !dictType.isBlank()) {
      where.append(" AND dict_type LIKE ? ");
      args.add("%" + dictType + "%");
    }
    if (dictName != null && !dictName.isBlank()) {
      where.append(" AND dict_name LIKE ? ");
      args.add("%" + dictName + "%");
    }
    long total = db.queryForLong("SELECT COUNT(*) FROM sys_dict_type" + where, args.toArray());
    List<Object> pageArgs = new ArrayList<>(args);
    pageArgs.add(pageSize);
    pageArgs.add((long) (pageNo - 1) * pageSize);
    List<DictTypeView> list = db.query(
        "SELECT t.*, (SELECT COUNT(*) FROM sys_dict_data d WHERE d.dict_type=t.dict_type) "
        + "AS data_count FROM sys_dict_type t" + where + " ORDER BY t.id LIMIT ? OFFSET ?",
        r -> new DictTypeView(r.getLong("id"), r.getString("dict_type"),
            r.getString("dict_name"), r.getLong("data_count"), r.getLocalDateTime("create_time")),
        pageArgs.toArray());
    return PageResult.of(total, list);
  }

  public List<DictDataView> dictData(String dictType) {
    return db.query("SELECT * FROM sys_dict_data WHERE dict_type=? ORDER BY sort_order, id",
        r -> new DictDataView(r.getLong("id"), r.getString("dict_type"),
            r.getString("dict_label"), r.getString("dict_value"), r.getInteger("sort_order")),
        dictType);
  }

  public List<DictItemView> dictItems(String dictType) {
    return db.query("SELECT dict_label, dict_value FROM sys_dict_data WHERE dict_type=? ORDER BY sort_order, id",
        r -> new DictItemView(r.getString("dict_label"), r.getString("dict_value")), dictType);
  }

  public long insertDictType(String type, String name) {
    long id = io.nova.demo.support.Ids.next();
    db.update("INSERT INTO sys_dict_type (id, dict_type, dict_name) VALUES (?,?,?)", id, type, name);
    return id;
  }

  public void updateDictType(long id, String name) {
    db.update("UPDATE sys_dict_type SET dict_name=? WHERE id=?", name, id);
  }

  public void deleteDictType(long id) {
    String type = db.queryOne("SELECT dict_type FROM sys_dict_type WHERE id=?",
        r -> r.getString("dict_type"), id).orElse(null);
    if (type != null) {
      db.update("DELETE FROM sys_dict_data WHERE dict_type=?", type);
    }
    db.update("DELETE FROM sys_dict_type WHERE id=?", id);
  }

  public long insertDictData(String type, String label, String value, int sortOrder) {
    long id = io.nova.demo.support.Ids.next();
    db.update("INSERT INTO sys_dict_data (id, dict_type, dict_label, dict_value, sort_order) "
        + "VALUES (?,?,?,?,?)", id, type, label, value, sortOrder);
    return id;
  }

  public void updateDictData(long id, String label, String value, int sortOrder) {
    db.update("UPDATE sys_dict_data SET dict_label=?, dict_value=?, sort_order=? WHERE id=?",
        label, value, sortOrder, id);
  }

  public void deleteDictData(long id) {
    db.update("DELETE FROM sys_dict_data WHERE id=?", id);
  }

  // ---------------- 操作日志 ----------------

  public void insertOperLog(OperLogRecord log) {
    db.update("INSERT INTO sys_oper_log (id, tenant_id, user_id, module, perm_code, method, "
            + "request_params, status, error_msg, ip, trace_id) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
        io.nova.demo.support.Ids.next(), log.tenantId(), log.userId(), log.module(),
        log.permCode(), log.method(), log.requestParams(), log.status(), log.errorMsg(),
        log.ip(), log.traceId());
  }

  public PageResult<OperLogView> pageOperLogs(Long tenantId, Long userId, String module,
                                              Integer status, LocalDateTime startTime,
                                              LocalDateTime endTime, int pageNo, int pageSize) {
    StringBuilder where = new StringBuilder(" WHERE 1=1 ");
    List<Object> args = new ArrayList<>();
    if (tenantId != null) {
      where.append(" AND tenant_id=? ");
      args.add(tenantId);
    }
    if (userId != null) {
      where.append(" AND user_id=? ");
      args.add(userId);
    }
    if (module != null && !module.isBlank()) {
      where.append(" AND module LIKE ? ");
      args.add("%" + module + "%");
    }
    if (status != null) {
      where.append(" AND status=? ");
      args.add(status);
    }
    if (startTime != null) {
      where.append(" AND create_time>=? ");
      args.add(startTime);
    }
    if (endTime != null) {
      where.append(" AND create_time<=? ");
      args.add(endTime);
    }
    long total = db.queryForLong("SELECT COUNT(*) FROM sys_oper_log" + where, args.toArray());
    List<Object> pageArgs = new ArrayList<>(args);
    pageArgs.add(pageSize);
    pageArgs.add((long) (pageNo - 1) * pageSize);
    List<OperLogView> list = db.query(
        "SELECT * FROM sys_oper_log" + where
            + " ORDER BY create_time DESC, id DESC LIMIT ? OFFSET ?",
        r -> new OperLogView(r.getLong("id"), r.getLong("tenant_id"), r.getLong("user_id"),
            r.getString("module"), r.getString("perm_code"), r.getString("method"),
            r.getString("request_params"), r.getInteger("status"), r.getString("error_msg"),
            r.getString("ip"), r.getString("trace_id"), r.getLocalDateTime("create_time")),
        pageArgs.toArray());
    return PageResult.of(total, list);
  }

  // ---------------- 租户数据导出 ----------------

  public List<String> tenantScopedTables() {
    return db.query("SELECT table_name FROM information_schema.columns "
            + "WHERE table_schema = DATABASE() AND column_name = 'tenant_id' ORDER BY table_name",
        r -> r.getString("table_name"));
  }

  public List<String> tableColumns(String table) {
    return db.query("SELECT column_name FROM information_schema.columns "
            + "WHERE table_schema = DATABASE() AND table_name = ? ORDER BY ordinal_position",
        r -> r.getString("column_name"), table);
  }

  public List<java.util.Map<String, String>> selectTenantRows(String table, List<String> columns,
                                                             long tenantId) {
    String sql = switch (table) {
      case "sys_user_role" -> "SELECT * FROM sys_user_role WHERE user_id IN "
          + "(SELECT id FROM sys_user WHERE tenant_id = ?)";
      case "sys_role_menu" -> "SELECT * FROM sys_role_menu WHERE role_id IN "
          + "(SELECT id FROM sys_role WHERE tenant_id = ?)";
      case "sys_role_dept" -> "SELECT * FROM sys_role_dept WHERE role_id IN "
          + "(SELECT id FROM sys_role WHERE tenant_id = ?)";
      default -> "SELECT * FROM " + table + " WHERE tenant_id = ?";
    };
    return db.query(sql, r -> {
      java.util.Map<String, String> row = new java.util.LinkedHashMap<>();
      for (String column : columns) {
        Object value = r.getObject(column);
        row.put(column, value == null ? "" : String.valueOf(value));
      }
      return row;
    }, tenantId);
  }

  private static String maskPhone(String phone) {
    if (phone == null || phone.length() < 7) {
      return phone;
    }
    return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
  }
}
