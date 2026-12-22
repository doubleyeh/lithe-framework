package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.common.PageResult;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.dto.Dtos.TaskRunLogView;
import io.nova.demo.dto.Dtos.TaskSummaryView;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/** 平台级定时任务执行历史与手动触发。 */
@Component
public class TaskLogService {

  private static final String APPLY_PACKAGE_CHANGES = "套餐变更生效";

  private final SqlRepo repo;
  private final TenantService tenantService;

  public TaskLogService(SqlRepo repo, TenantService tenantService) {
    this.repo = repo;
    this.tenantService = tenantService;
  }

  public PageResult<TaskRunLogView> page(String taskName, Integer status, int pageNo, int pageSize) {
    return repo.pageTaskRunLogs(taskName, status, Math.max(pageNo, 1), Math.max(pageSize, 1));
  }

  public List<TaskSummaryView> summaries() {
    return repo.distinctTaskNames().stream().map(taskName -> {
      PageResult<TaskRunLogView> latest = page(taskName, null, 1, 1);
      TaskRunLogView last = latest.list().isEmpty() ? null : latest.list().get(0);
      return new TaskSummaryView(taskName, latest.total(),
          last == null ? null : last.startTime(),
          last == null ? null : last.status(),
          last == null ? null : last.statusText(),
          last == null ? null : last.durationMs());
    }).toList();
  }

  /** 可手动触发的任务名；危险任务不注册，不存在 HTTP 入口。 */
  public List<String> manualTasks() {
    return List.of(APPLY_PACKAGE_CHANGES);
  }

  public void trigger(String taskName) {
    if (!APPLY_PACKAGE_CHANGES.equals(taskName)) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "该任务不支持手动触发: " + taskName);
    }
    LocalDateTime start = LocalDateTime.now();
    try {
      tenantService.applyDue();
      record(taskName, 1, start, null);
    } catch (RuntimeException ex) {
      record(taskName, 2, start, ex.getMessage());
      throw ex;
    }
  }

  private void record(String taskName, int status, LocalDateTime start, String errorMsg) {
    LocalDateTime end = LocalDateTime.now();
    long durationMs = Duration.between(start, end).toMillis();
    String error = errorMsg != null && errorMsg.length() > 1000
        ? errorMsg.substring(0, 1000) : errorMsg;
    repo.insertTaskRunLog(taskName, status, start, end, durationMs, error);
  }
}
