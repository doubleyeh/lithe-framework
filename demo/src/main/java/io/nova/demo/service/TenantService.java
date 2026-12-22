package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.data.Transactional;
import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.common.PageResult;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.dto.Dtos.PackageChangeView;
import io.nova.demo.dto.Dtos.TenantCreateRequest;
import io.nova.demo.dto.Dtos.TenantCreateResponse;
import io.nova.demo.dto.Dtos.TenantExpireTimeRequest;
import io.nova.demo.dto.Dtos.TenantPackageChangeRequest;
import io.nova.demo.dto.Dtos.TenantView;
import io.nova.demo.data.Entities.SysTenant;
import io.nova.demo.support.CurrentUser;
import io.nova.demo.support.DemoConfig;
import io.nova.demo.support.Ids;
import io.nova.demo.support.Passwords;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 租户管理：建租户（含默认角色/套餐菜单/根部门/管理员）、启停、有效期、套餐变更。 */
@Component
public class TenantService {

  private final SqlRepo repo;
  private final AuditService audit;
  private final PermissionService permissions;
  private final DemoConfig config;
  private final TenantDataExporter exporter;

  public TenantService(SqlRepo repo, AuditService audit, PermissionService permissions,
                       DemoConfig config, TenantDataExporter exporter) {
    this.repo = repo;
    this.audit = audit;
    this.permissions = permissions;
    this.config = config;
    this.exporter = exporter;
  }

  public PageResult<TenantView> page(String code, Integer status, int pageNo, int pageSize) {
    if (pageNo < 1 || pageSize < 1 || pageSize > 200) {
      throw new BusinessException(ErrorCode.PARAM_INVALID);
    }
    return repo.pageTenants(code, status, pageNo, pageSize);
  }

  @Transactional
  public TenantCreateResponse create(TenantCreateRequest request) {
    requirePlatform();
    if (request == null || request.tenantCode() == null
        || !request.tenantCode().matches("^[a-z][a-z0-9-]{1,31}$")
        || request.tenantName() == null || request.tenantName().isBlank()
        || request.packageId() == null || request.adminUsername() == null
        || !request.adminUsername().matches("^[a-zA-Z][a-zA-Z0-9_]{2,63}$")) {
      throw new BusinessException(ErrorCode.PARAM_INVALID);
    }
    if (repo.tenantByCode(request.tenantCode()).isPresent()) {
      throw new BusinessException(ErrorCode.DATA_CONFLICT, "租户编码已存在");
    }
    if (repo.packageById(request.packageId()).isEmpty()) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "套餐不存在");
    }

    long tenantId = repo.insertTenant(request.tenantCode(), request.tenantName(),
        request.packageId(), request.expireTime());
    long rootDeptId = repo.insertDept(tenantId, 0, "", "总部", 1, 1);
    long roleId = repo.insertRole(tenantId, "admin", "管理员", 5, 1, CurrentUser.userId());
    repo.db().update("UPDATE sys_role SET is_default=1 WHERE id=?", roleId);

    String raw = request.adminPassword();
    boolean generated = raw == null || raw.isBlank();
    if (generated) {
      raw = Passwords.random();
    } else {
      require(raw.length() >= 8 && raw.length() <= 32, ErrorCode.PARAM_INVALID, "初始密码长度需为8-32位");
    }
    long adminId = repo.insertUser(tenantId, rootDeptId, request.adminUsername(),
        Passwords.encode(raw), request.adminNickname(), null, 1, generated ? 1 : 0,
        LocalDateTime.now(), CurrentUser.userId());
    repo.db().update("INSERT INTO sys_user_role (user_id, role_id) VALUES (?,?)", adminId, roleId);

    for (Long menuId : repo.packageMenuIds(request.packageId())) {
      repo.db().update("INSERT INTO sys_role_menu (role_id, menu_id) VALUES (?,?)", roleId, menuId);
    }
    audit.record("租户管理", "system:tenant:create", "POST /system/tenants",
        request.tenantCode(), 1, null, CurrentUser.username());
    return new TenantCreateResponse(tenantId, adminId, request.adminUsername(),
        generated ? raw : null, generated, roleId, rootDeptId);
  }

  @Transactional
  public void changeStatus(long tenantId, int status) {
    requirePlatform();
    var tenant = repo.tenantById(tenantId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    require(tenant.status() != 1 || status == 1 || tenant.id() != 1,
        ErrorCode.FORBIDDEN, "平台租户不允许停用");
    repo.setTenantStatus(tenantId, status);
    audit.record("租户管理", "system:tenant:status", "PUT /system/tenants/" + tenantId + "/status",
        String.valueOf(status), 1, null, CurrentUser.username());
  }

  @Transactional
  public void changeExpireTime(long tenantId, TenantExpireTimeRequest request) {
    requirePlatform();
    repo.tenantById(tenantId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    repo.setTenantExpireTime(tenantId, request == null ? null : request.expireTime());
    audit.record("租户管理", "system:tenant:expire-time",
        "PUT /system/tenants/" + tenantId + "/expire-time", null, 1, null, CurrentUser.username());
  }

  @Transactional
  public void changePackage(long tenantId, TenantPackageChangeRequest request) {
    requirePlatform();
    if (request == null || request.packageId() == null) {
      throw new BusinessException(ErrorCode.PARAM_INVALID);
    }
    var tenant = repo.tenantById(tenantId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    if (repo.packageById(request.packageId()).isEmpty()) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "套餐不存在");
    }
    Set<Long> target = new HashSet<>(repo.packageMenuIds(request.packageId()));
    Long defaultRole = repo.db().queryOne("SELECT id FROM sys_role WHERE tenant_id=? AND is_default=1",
        r -> r.getLong("id"), tenantId).orElse(null);
    Set<Long> current = defaultRole == null ? Set.of()
        : new HashSet<>(repo.menuIdsOfRole(defaultRole));

    Set<Long> added = new HashSet<>(target);
    added.removeAll(current);
    Set<Long> revoked = new HashSet<>(current);
    revoked.removeAll(target);

    LocalDate effective = request.effectiveDate() == null
        ? LocalDate.now() : request.effectiveDate();
    if (effective.isAfter(LocalDate.now())) {
      repo.insertPackageChange(tenantId, 1, tenant.packageId(), request.packageId(), effective,
          toJson(added), toJson(revoked));
      return;
    }
    repo.insertPackageChange(tenantId, 1, tenant.packageId(), request.packageId(), effective,
        toJson(added), toJson(revoked));
    repo.setTenantPackage(tenantId, request.packageId());
    syncMenus(tenantId, defaultRole, added, revoked);
    permissions.invalidate();
    audit.record("租户管理", "system:tenant:package", "PUT /system/tenants/" + tenantId + "/package",
        String.valueOf(request.packageId()), 1, null, CurrentUser.username());
  }

  public List<PackageChangeView> packageChanges(long tenantId) {
    requirePlatform();
    return repo.packageChanges(tenantId);
  }

  /** 注销租户：必须先禁用，记录保留期后的数据清理时间，期间可取消。 */
  @Transactional
  public void close(long tenantId) {
    requirePlatform();
    SysTenant tenant = repo.tenantById(tenantId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    if (tenant.status() == 1) {
      throw new BusinessException(ErrorCode.BUSINESS_ERROR, "请先禁用租户,再执行注销");
    }
    if (tenant.purgeAt() != null) {
      throw new BusinessException(ErrorCode.DATA_CONFLICT, "该租户已注销,无需重复操作");
    }
    repo.setTenantPurgeAt(tenantId, LocalDateTime.now().plusDays(config.tenantPurgeAfterDays()));
    audit.record("租户管理", "system:tenant:close", "PUT /system/tenants/" + tenantId + "/close",
        null, 1, null, CurrentUser.username());
  }

  /** 取消注销：保留期内有效，数据未动，只清掉清理时间（租户仍为禁用状态）。 */
  @Transactional
  public void cancelClose(long tenantId) {
    requirePlatform();
    SysTenant tenant = repo.tenantById(tenantId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    if (tenant.purgeAt() == null) {
      throw new BusinessException(ErrorCode.BUSINESS_ERROR, "该租户没有处于注销状态");
    }
    repo.setTenantPurgeAt(tenantId, null);
    audit.record("租户管理", "system:tenant:close",
        "PUT /system/tenants/" + tenantId + "/close/cancel", null, 1, null, CurrentUser.username());
  }

  public byte[] exportData(long tenantId) {
    requirePlatform();
    byte[] data = exporter.export(tenantId);
    audit.record("租户管理", "system:tenant:close",
        "GET /system/tenants/" + tenantId + "/data-export", null, 1, null, CurrentUser.username());
    return data;
  }

  /** 套餐变更到点生效：逐租户把套餐切到当前生效记录里的目标套餐，幂等。 */
  @Transactional
  public int applyDue() {
    LocalDate today = LocalDate.now();
    record DueChange(long tenantId, long newPackageId) {}
    List<DueChange> due = repo.db().query(
        "SELECT c.tenant_id, c.new_package_id FROM sys_tenant_package_change c "
            + "WHERE c.effective_date <= ? AND c.id = (SELECT MAX(c2.id) "
            + "FROM sys_tenant_package_change c2 WHERE c2.tenant_id = c.tenant_id "
            + "AND c2.effective_date <= ?)",
        r -> new DueChange(r.getLong("tenant_id"), r.getLong("new_package_id")), today, today);
    int applied = 0;
    for (DueChange change : due) {
      SysTenant tenant = repo.tenantById(change.tenantId()).orElse(null);
      if (tenant == null || (tenant.packageId() != null
          && tenant.packageId() == change.newPackageId())) {
        continue;
      }
      if (repo.packageById(change.newPackageId()).isEmpty()) {
        continue;
      }
      Long oldPackageId = tenant.packageId();
      Set<Long> oldMenus = oldPackageId == null ? Set.of()
          : new HashSet<>(repo.packageMenuIds(oldPackageId));
      Set<Long> newMenus = new HashSet<>(repo.packageMenuIds(change.newPackageId()));
      Set<Long> added = new HashSet<>(newMenus);
      added.removeAll(oldMenus);
      Set<Long> revoked = new HashSet<>(oldMenus);
      revoked.removeAll(newMenus);
      repo.setTenantPackage(change.tenantId(), change.newPackageId());
      repo.insertPackageChange(change.tenantId(), 3, oldPackageId, change.newPackageId(), today,
          toJson(added), toJson(revoked));
      permissions.invalidate();
      applied++;
    }
    return applied;
  }

  private void syncMenus(long tenantId, Long defaultRole, Set<Long> added, Set<Long> revoked) {
    if (defaultRole != null) {
      for (Long menuId : added) {
        repo.db().update("INSERT IGNORE INTO sys_role_menu (role_id, menu_id) VALUES (?,?)",
            defaultRole, menuId);
      }
    }
    if (!revoked.isEmpty()) {
      List<Object> args = new ArrayList<>();
      args.add(tenantId);
      args.addAll(revoked);
      String marks = revoked.stream().map(x -> "?").collect(java.util.stream.Collectors.joining(","));
      repo.db().update("DELETE rm FROM sys_role_menu rm JOIN sys_role r ON r.id=rm.role_id "
          + "WHERE r.tenant_id=? AND rm.menu_id IN (" + marks + ")", args.toArray());
    }
  }

  private static String toJson(Set<Long> ids) {
    if (ids.isEmpty()) {
      return "[]";
    }
    return "[" + ids.stream().map(String::valueOf)
        .collect(java.util.stream.Collectors.joining(",")) + "]";
  }

  private void requirePlatform() {
    if (!CurrentUser.superUser()) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
  }

  private static void require(boolean condition, ErrorCode code, String message) {
    if (!condition) {
      throw new BusinessException(code, message);
    }
  }
}
