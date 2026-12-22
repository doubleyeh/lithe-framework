package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.common.PageResult;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.dto.Dtos.OperLogView;
import io.nova.demo.support.CurrentUser;

/** 操作日志查询（只读）。 */
@Component
public class OperLogService {

  private final SqlRepo repo;

  public OperLogService(SqlRepo repo) {
    this.repo = repo;
  }

  public PageResult<OperLogView> page(Long tenantId, Long userId, String module, Integer status,
                                      int pageNo, int pageSize) {
    if (pageNo < 1 || pageSize < 1 || pageSize > 200) {
      throw new BusinessException(ErrorCode.PARAM_INVALID);
    }
    Long effectiveTenant = CurrentUser.superUser() ? tenantId : CurrentUser.tenantId();
    return repo.pageOperLogs(effectiveTenant, userId, module, status, null, null, pageNo, pageSize);
  }
}
