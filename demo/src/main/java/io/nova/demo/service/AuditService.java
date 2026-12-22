package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.demo.data.OperLogRecord;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.support.CurrentUser;

/** 操作日志写入：失败场景 tenant/user 允许为空，不阻塞主流程。 */
@Component
public class AuditService {

  private final SqlRepo repo;

  public AuditService(SqlRepo repo) {
    this.repo = repo;
  }

  public void record(String module, String permCode, String method, String params,
                     int status, String error, String username) {
    Long tenantId = CurrentUser.present() ? CurrentUser.tenantId() : null;
    Long userId = CurrentUser.present() ? CurrentUser.userId() : null;
    String ip = null;
    try {
      repo.insertOperLog(new OperLogRecord(tenantId, userId, module, permCode, method,
          truncate(params), status, truncate(error), ip, null));
    } catch (RuntimeException ignored) {
      // 审计写入失败不影响业务主流程
    }
  }

  private static String truncate(String value) {
    if (value == null) {
      return null;
    }
    return value.length() > 4000 ? value.substring(0, 4000) : value;
  }
}
