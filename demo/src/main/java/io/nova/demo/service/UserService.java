package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.data.Transactional;
import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.common.PageResult;
import io.nova.demo.data.Entities.SysUser;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.dto.Dtos.UserCreateResponse;
import io.nova.demo.dto.Dtos.UserResetPasswordResponse;
import io.nova.demo.dto.Dtos.UserSaveRequest;
import io.nova.demo.dto.Dtos.UserView;
import io.nova.demo.support.CurrentUser;
import io.nova.demo.support.Passwords;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** 用户管理：CRUD、启停、重置密码、解锁，含数据权限范围。 */
@Component
public class UserService {

  private record Scope(boolean allTenants, Set<Long> visibleDeptIds, boolean selfOnly) {}

  private final SqlRepo repo;
  private final AuditService audit;
  private final PermissionService permissions;

  public UserService(SqlRepo repo, AuditService audit, PermissionService permissions) {
    this.repo = repo;
    this.audit = audit;
    this.permissions = permissions;
  }

  public PageResult<UserView> page(String username, Long deptId, Integer status,
                                   int pageNo, int pageSize) {
    checkPage(pageNo, pageSize);
    Scope scope = dataScope();
    return repo.pageUsers(CurrentUser.tenantId(), scope.allTenants(), username, deptId, status,
        scope.visibleDeptIds(), scope.selfOnly(), CurrentUser.userId(), pageNo, pageSize);
  }

  public UserView detail(long userId) {
    return repo.userView(CurrentUser.tenantId(), CurrentUser.superUser(), userId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
  }

  @Transactional
  public UserCreateResponse create(UserSaveRequest request) {
    require(request != null && validUsername(request.username()), ErrorCode.PARAM_INVALID);
    long tenantId = CurrentUser.tenantId();
    if (repo.userByUsername(tenantId, request.username()).isPresent()) {
      throw new BusinessException(ErrorCode.DATA_CONFLICT, "用户名已存在");
    }
    if (request.phone() != null && !request.phone().isBlank()) {
      long count = repo.db().queryForLong(
          "SELECT COUNT(*) FROM sys_user WHERE tenant_id=? AND phone=?", tenantId, request.phone());
      if (count > 0) {
        throw new BusinessException(ErrorCode.DATA_CONFLICT, "手机号已存在");
      }
    }
    String raw = request.password();
    boolean generated = raw == null || raw.isBlank();
    if (generated) {
      raw = Passwords.random();
    } else {
      require(raw.length() >= 8 && raw.length() <= 32, ErrorCode.PARAM_INVALID);
    }
    long id = repo.insertUser(tenantId, request.deptId(), request.username(),
        Passwords.encode(raw), request.nickname(), request.phone(),
        request.status() == null ? 1 : request.status(), generated ? 1 : 0,
        LocalDateTime.now(), CurrentUser.userId());
    if (request.roleIds() != null && !request.roleIds().isEmpty()) {
      checkRoles(request.roleIds(), tenantId);
      repo.replaceUserRoles(id, request.roleIds());
    }
    permissions.invalidate();
    audit.record("用户管理", "system:user:create", "POST /system/users", request.username(), 1,
        null, CurrentUser.username());
    return new UserCreateResponse(id, request.username(), generated ? raw : null, generated);
  }

  @Transactional
  public void update(long userId, UserSaveRequest request) {
    require(request != null && validUsername(request.username()), ErrorCode.PARAM_INVALID);
    SysUser existing = repo.userById(userId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    require(existing.tenantId() == CurrentUser.tenantId() || CurrentUser.superUser(),
        ErrorCode.NOT_FOUND);
    require(existing.username().equals(request.username()), ErrorCode.PARAM_INVALID, "用户名不允许修改");
    repo.updateUser(userId, request.deptId(), request.nickname(), request.phone(),
        request.status() == null ? existing.status() : request.status());
    if (request.roleIds() != null) {
      checkRoles(request.roleIds(), existing.tenantId());
      repo.replaceUserRoles(userId, request.roleIds());
    }
    permissions.invalidate();
    audit.record("用户管理", "system:user:update", "PUT /system/users/" + userId,
        request.username(), 1, null, CurrentUser.username());
  }

  @Transactional
  public void delete(long userId) {
    SysUser user = repo.userById(userId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    require(user.tenantId() == CurrentUser.tenantId() || CurrentUser.superUser(),
        ErrorCode.NOT_FOUND);
    require(user.isSuper() != 1, ErrorCode.FORBIDDEN, "不允许删除平台超管");
    repo.deleteUser(userId);
    permissions.invalidate();
    audit.record("用户管理", "system:user:delete", "DELETE /system/users/" + userId,
        null, 1, null, CurrentUser.username());
  }

  @Transactional
  public void changeStatus(long userId, int status) {
    SysUser user = repo.userById(userId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    require(user.tenantId() == CurrentUser.tenantId() || CurrentUser.superUser(),
        ErrorCode.NOT_FOUND);
    repo.setUserStatus(userId, status);
    audit.record("用户管理", "system:user:status", "PUT /system/users/" + userId + "/status",
        String.valueOf(status), 1, null, CurrentUser.username());
  }

  @Transactional
  public UserResetPasswordResponse resetPassword(long userId) {
    SysUser user = repo.userById(userId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    require(user.tenantId() == CurrentUser.tenantId() || CurrentUser.superUser(),
        ErrorCode.NOT_FOUND);
    String raw = Passwords.random();
    repo.setUserPassword(userId, Passwords.encode(raw), 1, LocalDateTime.now());
    audit.record("用户管理", "system:user:reset-password",
        "POST /system/users/" + userId + "/password/reset", null, 1, null, CurrentUser.username());
    return new UserResetPasswordResponse(userId, user.username(), raw, true);
  }

  @Transactional
  public void unlock(long userId) {
    SysUser user = repo.userById(userId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    require(user.tenantId() == CurrentUser.tenantId() || CurrentUser.superUser(),
        ErrorCode.NOT_FOUND);
    repo.unlockUser(userId);
    audit.record("用户管理", "system:user:unlock", "POST /system/users/" + userId + "/unlock",
        null, 1, null, CurrentUser.username());
  }

  private void checkRoles(List<Long> roleIds, long tenantId) {
    for (Long roleId : roleIds) {
      var role = repo.roleById(roleId)
          .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "角色不存在"));
      require(role.tenantId() == tenantId, ErrorCode.PARAM_INVALID, "角色不属于当前租户");
    }
  }

  /** 多角色数据范围取最大值（最宽）。 */
  private Scope dataScope() {
    if (CurrentUser.superUser()) {
      return new Scope(true, null, false);
    }
    int scope = 1;
    List<Long> roleIds = repo.roleIdsOfUser(CurrentUser.userId());
    for (Long roleId : roleIds) {
      var role = repo.roleById(roleId);
      if (role.isPresent()) {
        scope = Math.max(scope, role.get().dataScope());
      }
    }
    return switch (scope) {
      case 1 -> new Scope(false, Set.of(), true);
      case 2 -> {
        SysUser me = repo.userById(CurrentUser.userId()).orElseThrow();
        yield new Scope(false, me.deptId() == null ? Set.of() : Set.of(me.deptId()), false);
      }
      case 3 -> {
        SysUser me = repo.userById(CurrentUser.userId()).orElseThrow();
        yield new Scope(false, me.deptId() == null ? Set.of()
            : repo.descendantDeptIds(CurrentUser.tenantId(), me.deptId()), false);
      }
      case 4 -> new Scope(false, Set.copyOf(repo.customDeptIdsOfUser(CurrentUser.userId())), false);
      default -> new Scope(false, null, false);
    };
  }

  private static boolean validUsername(String value) {
    return value != null && value.matches("^[a-zA-Z][a-zA-Z0-9_]{2,63}$");
  }

  private static void checkPage(int pageNo, int pageSize) {
    if (pageNo < 1 || pageSize < 1 || pageSize > 200) {
      throw new BusinessException(ErrorCode.PARAM_INVALID);
    }
  }

  private static void require(boolean condition, ErrorCode code) {
    if (!condition) {
      throw new BusinessException(code);
    }
  }

  private static void require(boolean condition, ErrorCode code, String message) {
    if (!condition) {
      throw new BusinessException(code, message);
    }
  }
}
