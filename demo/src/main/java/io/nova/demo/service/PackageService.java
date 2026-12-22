package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.data.Transactional;
import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.common.PageResult;
import io.nova.demo.data.Entities.SysMenu;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.dto.Dtos.MenuTreeNode;
import io.nova.demo.dto.Dtos.PackageMenuSaveRequest;
import io.nova.demo.dto.Dtos.PackageSaveRequest;
import io.nova.demo.dto.Dtos.PackageView;
import io.nova.demo.support.CurrentUser;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** 套餐管理：套餐定义 + 套餐菜单（触发租户权限同步）。 */
@Component
public class PackageService {

  private final SqlRepo repo;
  private final AuditService audit;
  private final PermissionService permissions;

  public PackageService(SqlRepo repo, AuditService audit, PermissionService permissions) {
    this.repo = repo;
    this.audit = audit;
    this.permissions = permissions;
  }

  public PageResult<PackageView> list(int pageNo, int pageSize) {
    requirePlatform();
    if (pageNo < 1 || pageSize < 1 || pageSize > 200) {
      throw new BusinessException(ErrorCode.PARAM_INVALID);
    }
    return repo.pagePackages(pageNo, pageSize);
  }

  @Transactional
  public long create(PackageSaveRequest request) {
    requirePlatform();
    validate(request);
    long id = repo.insertPackage(request.packageName(), request.remark(),
        request.status() == null ? 1 : request.status());
    audit.record("套餐管理", "system:package:create", "POST /system/packages",
        request.packageName(), 1, null, CurrentUser.username());
    return id;
  }

  @Transactional
  public void update(long packageId, PackageSaveRequest request) {
    requirePlatform();
    validate(request);
    repo.packageById(packageId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    repo.updatePackage(packageId, request.packageName(), request.remark(),
        request.status() == null ? 1 : request.status());
    audit.record("套餐管理", "system:package:update", "PUT /system/packages/" + packageId,
        request.packageName(), 1, null, CurrentUser.username());
  }

  @Transactional
  public void disable(long packageId) {
    requirePlatform();
    repo.packageById(packageId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    repo.setPackageStatus(packageId, 0);
    audit.record("套餐管理", "system:package:update", "PUT /system/packages/" + packageId + "/disable",
        null, 1, null, CurrentUser.username());
  }

  public List<MenuTreeNode> grantableMenus(long packageId) {
    requirePlatform();
    repo.packageById(packageId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    return PermissionService.menuTreeOf(repo.allMenus(1, null).stream()
        .filter(m -> m.isPlatform() == 0).toList());
  }

  public List<Long> menus(long packageId) {
    requirePlatform();
    repo.packageById(packageId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    return repo.packageMenuIds(packageId);
  }

  @Transactional
  public void saveMenus(long packageId, PackageMenuSaveRequest request) {
    requirePlatform();
    repo.packageById(packageId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    List<Long> menuIds = request.menuIds() == null ? List.of() : request.menuIds();
    Set<Long> all = repo.allMenus(null, null).stream().map(SysMenu::id)
        .collect(Collectors.toSet());
    Set<Long> platform = repo.allMenus(null, null).stream()
        .filter(m -> m.isPlatform() == 1).map(SysMenu::id).collect(Collectors.toSet());
    for (Long menuId : menuIds) {
      if (!all.contains(menuId) || platform.contains(menuId)) {
        throw new BusinessException(ErrorCode.PARAM_INVALID, "套餐不能包含平台专用或不存在的菜单");
      }
    }
    Set<Long> target = new HashSet<>(menuIds);
    for (Long menuId : target) {
      SysMenu menu = repo.menuById(menuId).orElseThrow();
      long parent = menu.parentId();
      while (parent != 0) {
        if (!target.contains(parent)) {
          throw new BusinessException(ErrorCode.PARAM_INVALID, "菜单父链不完整");
        }
        parent = repo.menuById(parent).orElseThrow().parentId();
      }
    }

    Set<Long> current = new HashSet<>(repo.packageMenuIds(packageId));
    Set<Long> added = new HashSet<>(target);
    added.removeAll(current);
    Set<Long> revoked = new HashSet<>(current);
    revoked.removeAll(target);

    repo.replacePackageMenus(packageId, target);
    List<Long> tenantIds = repo.db().query("SELECT id FROM tenant WHERE package_id=?",
        r -> r.getLong("id"), packageId);
    for (Long tenantId : tenantIds) {
      Long defaultRole = repo.db().queryOne(
          "SELECT id FROM sys_role WHERE tenant_id=? AND is_default=1",
          r -> r.getLong("id"), tenantId).orElse(null);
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
        String marks = revoked.stream().map(x -> "?").collect(Collectors.joining(","));
        repo.db().update("DELETE rm FROM sys_role_menu rm JOIN sys_role r ON r.id=rm.role_id "
            + "WHERE r.tenant_id=? AND rm.menu_id IN (" + marks + ")", args.toArray());
      }
      repo.insertPackageChange(tenantId, 2, packageId, packageId, LocalDate.now(),
          json(added), json(revoked));
    }
    permissions.invalidate();
    audit.record("套餐管理", "system:package:update", "PUT /system/packages/" + packageId + "/menus",
        String.valueOf(menuIds.size()), 1, null, CurrentUser.username());
  }

  private static String json(Set<Long> ids) {
    return ids.isEmpty() ? "[]"
        : "[" + ids.stream().map(String::valueOf).collect(Collectors.joining(",")) + "]";
  }

  private void requirePlatform() {
    if (!CurrentUser.superUser()) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
  }

  private static void validate(PackageSaveRequest request) {
    if (request == null || request.packageName() == null || request.packageName().isBlank()) {
      throw new BusinessException(ErrorCode.PARAM_INVALID);
    }
  }
}
