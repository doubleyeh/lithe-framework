package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.data.Transactional;
import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.data.Entities.SysMenu;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.dto.Dtos.MenuSaveRequest;
import io.nova.demo.dto.Dtos.MenuTreeNode;
import io.nova.demo.support.CurrentUser;
import java.util.List;

/** 菜单/权限点维护（平台级）。 */
@Component
public class MenuService {

  private final SqlRepo repo;
  private final AuditService audit;
  private final PermissionService permissions;

  public MenuService(SqlRepo repo, AuditService audit, PermissionService permissions) {
    this.repo = repo;
    this.audit = audit;
    this.permissions = permissions;
  }

  public List<MenuTreeNode> tree(Integer status, Integer menuType) {
    return PermissionService.menuTreeOf(repo.allMenus(status, menuType));
  }

  @Transactional
  public long create(MenuSaveRequest request) {
    validate(request);
    if (request.permCode() != null && !request.permCode().isBlank()
        && repo.db().queryForLong("SELECT COUNT(*) FROM sys_menu WHERE perm_code=?",
        request.permCode()) > 0) {
      throw new BusinessException(ErrorCode.DATA_CONFLICT, "权限标识已存在");
    }
    long id = repo.insertMenu(request.parentId(), request.menuName(), request.menuType(),
        request.routePath(), blankToNull(request.permCode()), request.icon(),
        Boolean.TRUE.equals(request.isPlatform()) ? 1 : 0,
        request.sortOrder() == null ? 0 : request.sortOrder(),
        request.status() == null ? 1 : request.status(), CurrentUser.userId());
    permissions.invalidate();
    audit.record("菜单管理", "system:menu:create", "POST /system/menus",
        request.menuName(), 1, null, CurrentUser.username());
    return id;
  }

  @Transactional
  public void update(long menuId, MenuSaveRequest request) {
    validate(request);
    repo.menuById(menuId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    if (request.permCode() != null && !request.permCode().isBlank()) {
      long count = repo.db().queryForLong(
          "SELECT COUNT(*) FROM sys_menu WHERE perm_code=? AND id<>?", request.permCode(), menuId);
      if (count > 0) {
        throw new BusinessException(ErrorCode.DATA_CONFLICT, "权限标识已存在");
      }
    }
    repo.updateMenu(menuId, request.parentId(), request.menuName(), request.menuType(),
        request.routePath(), blankToNull(request.permCode()), request.icon(),
        request.sortOrder() == null ? 0 : request.sortOrder(),
        Boolean.TRUE.equals(request.isPlatform()) ? 1 : 0,
        request.status() == null ? 1 : request.status());
    permissions.invalidate();
    audit.record("菜单管理", "system:menu:update", "PUT /system/menus/" + menuId,
        request.menuName(), 1, null, CurrentUser.username());
  }

  @Transactional
  public void delete(long menuId) {
    SysMenu menu = repo.menuById(menuId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    long children = repo.db().queryForLong("SELECT COUNT(*) FROM sys_menu WHERE parent_id=?", menuId);
    if (children > 0) {
      throw new BusinessException(ErrorCode.DATA_CONFLICT, "存在子菜单，不允许删除");
    }
    repo.deleteMenu(menuId);
    permissions.invalidate();
    audit.record("菜单管理", "system:menu:delete", "DELETE /system/menus/" + menuId,
        menu.menuName(), 1, null, CurrentUser.username());
  }

  private static void validate(MenuSaveRequest request) {
    if (request == null || request.parentId() == null || request.menuName() == null
        || request.menuName().isBlank() || request.menuType() == null
        || request.menuType() < 1 || request.menuType() > 3) {
      throw new BusinessException(ErrorCode.PARAM_INVALID);
    }
    if (request.menuType() == 3 && (request.permCode() == null || request.permCode().isBlank())) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "按钮菜单必须填写权限标识");
    }
    if (request.permCode() != null && !request.permCode().isBlank()
        && !request.permCode().matches("^[a-z][a-z0-9]*(:[a-z][a-z0-9]*){1,3}$")) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "权限标识格式不正确");
    }
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value;
  }
}
