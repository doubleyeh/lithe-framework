package io.nova.demo.service;

import io.nova.demo.dto.Dtos.OperLogView;
import java.util.List;

/** 操作日志导出 CSV 的列定义，与 mini-mall 的 OperLogCsv 一致。 */
public final class OperLogCsv {

  public static final List<String> HEADERS = List.of(
      "时间", "租户ID", "用户ID", "模块", "权限码", "方法", "结果", "错误信息", "IP", "traceId",
      "请求参数", "ID");

  private OperLogCsv() {}

  public static List<String> cells(OperLogView view) {
    return List.of(
        String.valueOf(view.createTime()),
        view.tenantId() == null ? "" : String.valueOf(view.tenantId()),
        view.userId() == null ? "" : String.valueOf(view.userId()),
        view.module(),
        view.permCode() == null ? "" : view.permCode(),
        view.method(),
        view.status() != null && view.status() == 1 ? "成功" : "失败",
        view.errorMsg() == null ? "" : view.errorMsg(),
        view.ip() == null ? "" : view.ip(),
        view.traceId() == null ? "" : view.traceId(),
        view.requestParams() == null ? "" : view.requestParams(),
        String.valueOf(view.id()));
  }
}
