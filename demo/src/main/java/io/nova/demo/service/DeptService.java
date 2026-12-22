package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.data.Transactional;
import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.data.Entities.SysDept;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.dto.Dtos.DeptSaveRequest;
import io.nova.demo.dto.Dtos.DeptTreeNode;
import io.nova.demo.support.CurrentUser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 部门树维护。祖级链由服务端生成，不允许客户端提交。 */
@Component
public class DeptService {

  private final SqlRepo repo;
  private final AuditService audit;

  public DeptService(SqlRepo repo, AuditService audit) {
    this.repo = repo;
    this.audit = audit;
  }

  public List<DeptTreeNode> tree() {
    List<SysDept> depts = repo.deptTree(CurrentUser.tenantId());
    Map<Long, List<SysDept>> byParent = new LinkedHashMap<>();
    for (SysDept dept : depts) {
      byParent.computeIfAbsent(dept.parentId(), k -> new ArrayList<>()).add(dept);
    }
    return build(byParent, 0L);
  }

  @Transactional
  public long create(DeptSaveRequest request) {
    validate(request);
    String ancestors = ancestors(request.parentId());
    long id = repo.insertDept(CurrentUser.tenantId(), request.parentId(), ancestors,
        request.deptName(), request.sortOrder() == null ? 0 : request.sortOrder(),
        request.status() == null ? 1 : request.status());
    audit.record("部门管理", "system:dept:create", "POST /system/depts",
        request.deptName(), 1, null, CurrentUser.username());
    return id;
  }

  @Transactional
  public void update(long deptId, DeptSaveRequest request) {
    validate(request);
    SysDept dept = repo.deptById(deptId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    require(dept.tenantId() == CurrentUser.tenantId() || CurrentUser.superUser(),
        ErrorCode.NOT_FOUND);
    String ancestors = ancestors(request.parentId());
    if ((ancestors + ",").contains("," + deptId + ",")
        || ancestors.equals(String.valueOf(deptId))) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "不允许把部门挂到自己的子孙下");
    }
    repo.updateDept(deptId, request.parentId(), ancestors, request.deptName(),
        request.sortOrder() == null ? 0 : request.sortOrder(),
        request.status() == null ? 1 : request.status());
    audit.record("部门管理", "system:dept:update", "PUT /system/depts/" + deptId,
        request.deptName(), 1, null, CurrentUser.username());
  }

  @Transactional
  public void delete(long deptId) {
    SysDept dept = repo.deptById(deptId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    require(dept.tenantId() == CurrentUser.tenantId() || CurrentUser.superUser(),
        ErrorCode.NOT_FOUND);
    if (repo.db().queryForLong("SELECT COUNT(*) FROM sys_dept WHERE parent_id=?", deptId) > 0) {
      throw new BusinessException(ErrorCode.DATA_CONFLICT, "存在子部门，不允许删除");
    }
    if (repo.countUsersInDept(deptId) > 0) {
      throw new BusinessException(ErrorCode.DATA_CONFLICT, "部门下存在用户，不允许删除");
    }
    repo.deleteDept(deptId);
    audit.record("部门管理", "system:dept:delete", "DELETE /system/depts/" + deptId,
        dept.deptName(), 1, null, CurrentUser.username());
  }

  private String ancestors(long parentId) {
    if (parentId == 0) {
      return "";
    }
    SysDept parent = repo.deptById(parentId)
        .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "上级部门不存在"));
    require(parent.tenantId() == CurrentUser.tenantId() || CurrentUser.superUser(),
        ErrorCode.PARAM_INVALID);
    return parent.ancestors().isEmpty() ? String.valueOf(parentId)
        : parent.ancestors() + "," + parentId;
  }

  private static List<DeptTreeNode> build(Map<Long, List<SysDept>> byParent, long parentId) {
    List<SysDept> children = byParent.get(parentId);
    if (children == null || children.isEmpty()) {
      return List.of();
    }
    List<DeptTreeNode> nodes = new ArrayList<>();
    for (SysDept dept : children) {
      nodes.add(new DeptTreeNode(dept.id(), dept.parentId(), dept.ancestors(), dept.deptName(),
          dept.sortOrder(), dept.status(), build(byParent, dept.id())));
    }
    return nodes;
  }

  private static void validate(DeptSaveRequest request) {
    if (request == null || request.parentId() == null || request.deptName() == null
        || request.deptName().isBlank() || request.deptName().length() > 64) {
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
