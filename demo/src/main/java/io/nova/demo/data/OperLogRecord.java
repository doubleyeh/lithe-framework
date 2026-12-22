package io.nova.demo.data;

import java.time.LocalDateTime;

/** 操作日志写入记录。 */
public record OperLogRecord(
    Long tenantId, Long userId, String module, String permCode, String method,
    String requestParams, int status, String errorMsg, String ip, String traceId) {

  public static OperLogRecord failure(Long tenantId, Long userId, String module, String permCode,
                                      String method, String errorMsg, String ip) {
    return new OperLogRecord(tenantId, userId, module, permCode, method, null, 0, errorMsg, ip, null);
  }
}
