package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.data.Transactional;
import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.common.PageResult;
import io.nova.demo.data.Entities.SysMenu;
import io.nova.demo.data.Entities.SysRole;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.dto.Dtos.MenuTreeNode;
import io.nova.demo.dto.Dtos.RoleCreateRequest;
import io.nova.demo.dto.Dtos.RoleMenuGrantRequest;
import io.nova.demo.dto.Dtos.RoleView;
import io.nova.demo.support.CurrentUser;
import java.util.List;
import java.util.Set;

/** 角色管理与授权。授权候选集受租户套餐限制，越界直接拒绝。 */
@Component
public class RoleService {

  private final SqlRepo repo;
  private final AuditService audit;
  private final PermissionService permissions;

  public RoleService(SqlRepo repo, AuditService audit, PermissionService permissions) {
    this.repo = repo;
    this.audit = audit;
    this.permissions = permissions;
  }

  public PageResult<RoleView> page(String roleName, Integer status, int pageNo, int pageSize) {
    checkPage(pageNo, pageSize);
    return repo.pageRoles(CurrentUser.tenantId(), roleName, status, pageNo, pageSize);
  }

  @Transactional
  public long create(RoleCreateRequest request) {
    validate(request);
    long tenantId = CurrentUser.tenantId();
    if (repo.roleByKey(tenantId, request.roleKey()).isPresent()) {
      throw new BusinessException(ErrorCode.DATA_CONFLICT, "角色标识已存在");
    }
    long id = repo.insertRole(tenantId, request.roleKey(), request.roleName(),
        request.dataScope(), request.status() == null ? 1 : request.status(), CurrentUser.userId());
    if (request.deptIds() != null && !request.deptIds().isEmpty()) {
      repo.replaceRoleDepts(id, request.deptIds());
    }
    audit.record("角色管理", "system:role:create", "POST /system/roles",
        request.roleKey(), 1, null, CurrentUser.username());
    return id;
  }

  @Transactional
  public void update(long roleId, RoleCreateRequest request) {
    validate(request);
    SysRole role = requireRole(roleId);
    repo.updateRole(roleId, request.roleKey(), request.roleName(), request.dataScope());
    if (request.deptIds() != null) {
      repo.replaceRoleDepts(roleId, request.deptIds());
    }
    permissions.invalidate();
    audit.record("角色管理", "system:role:update", "PUT /system/roles/" + roleId,
        request.roleKey(), 1, null, CurrentUser.username());
  }

  @Transactional
  public void delete(long roleId) {
    SysRole role = requireRole(roleId);
    if (role.isDefault() == 1) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "默认管理员角色不允许删除");
    }
    repo.deleteRole(roleId);
    permissions.invalidate();
    audit.record("角色管理", "system:role:delete", "DELETE /system/roles/" + roleId,
        null, 1, null, CurrentUser.username());
  }

  @Transactional
  public void changeStatus(long roleId, int status) {
    requireRole(roleId);
    repo.setRoleStatus(roleId, status);
    permissions.invalidate();
    audit.record("角色管理", "system:role:status", "PUT /system/roles/" + roleId + "/status",
        String.valueOf(status), 1, null, CurrentUser.username());
  }

  public List<MenuTreeNode> grantableMenus(long roleId) {
    requireRole(roleId);
    Set<Long> allowed = new java.util.HashSet<>(repo.grantableMenuIds(CurrentUser.tenantId()));
    List<SysMenu> menus = repo.allMenus(1, null).stream()
        .filter(m -> allowed.contains(m.id())).toList();
    return PermissionService.menuTreeOf(menus);
  }

  public List<Long> grantedMenus(long roleId) {
    requireRole(roleId);
    return repo.menuIdsOfRole(roleId);
  }

  @Transactional
  public void grantMenus(long roleId, RoleMenuGrantRequest request) {
    SysRole role = requireRole(roleId);
    if (role.isDefault() == 1) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "默认管理员角色的菜单由套餐同步维护");
    }
    List<Long> menuIds = request.menuIds() == null ? List.of() : request.menuIds();
    Set<Long> allowed = new java.util.HashSet<>(repo.grantableMenuIds(CurrentUser.tenantId()));
    for (Long menuId : menuIds) {
      if (!allowed.contains(menuId)) {
        throw new BusinessException(ErrorCode.MENU_OUT_OF_PACKAGE);
      }
    }
    repo.replaceRoleMenus(roleId, menuIds);
    permissions.invalidate();
    audit.record("角色管理", "system:role:grant", "PUT /system/roles/" + roleId + "/menus",
        String.valueOf(menuIds.size()), 1, null, CurrentUser.username());
  }

  private SysRole requireRole(long roleId) {
    SysRole role = repo.roleById(roleId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    if (role.tenantId() != CurrentUser.tenantId() && !CurrentUser.superUser()) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return role;
  }

  private static void validate(RoleCreateRequest request) {
    if (request == null || request.roleKey() == null
        || !request.roleKey().matches("^[a-zA-Z][a-zA-Z0-9_]{1,63}$")
        || request.roleName() == null || request.roleName().isBlank()
        || request.dataScope() == null || request.dataScope() < 1 || request.dataScope() > 5) {
      throw new BusinessException(ErrorCode.PARAM_INVALID);
    }
    if (request.dataScope() == 4 && (request.deptIds() == null || request.deptIds().isEmpty())) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "自定义部门时部门不能为空");
    }
  }

  private static void checkPage(int pageNo, int pageSize) {
    if (pageNo < 1 || pageSize < 1 || pageSize > 200) {
      throw new BusinessException(ErrorCode.PARAM_INVALID);
    }
  }
}
