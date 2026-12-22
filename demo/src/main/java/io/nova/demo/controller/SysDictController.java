package io.nova.demo.controller;

import io.nova.aot.Body;
import io.nova.aot.Component;
import io.nova.aot.PathParam;
import io.nova.aot.QueryParam;
import io.nova.aot.Route;
import io.nova.common.HttpMethod;
import io.nova.demo.common.ApiResponse;
import io.nova.demo.common.PageResult;
import io.nova.demo.dto.Dtos.DictDataSaveRequest;
import io.nova.demo.dto.Dtos.DictDataView;
import io.nova.demo.dto.Dtos.DictItemView;
import io.nova.demo.dto.Dtos.DictTypeSaveRequest;
import io.nova.demo.dto.Dtos.DictTypeView;
import io.nova.demo.service.DictService;
import java.util.List;

/** 字典管理接口。 */
@Component
public class SysDictController {

  private final DictService dictService;

  public SysDictController(DictService dictService) {
    this.dictService = dictService;
  }

  public ApiResponse<PageResult<DictTypeView>> pageTypes(
      @QueryParam("dictType") String dictType,
      @QueryParam("dictName") String dictName,
      @QueryParam("pageNo") String pageNo,
      @QueryParam("pageSize") String pageSize) {
    return ApiResponse.ok(dictService.types(dictType, dictName,
        SysUserController.parseIntOrDefault(pageNo, 1),
        SysUserController.parseIntOrDefault(pageSize, 10)));
  }

  public ApiResponse<Long> createType(@Body DictTypeSaveRequest request) {
    return ApiResponse.ok(dictService.createType(request));
  }

  public ApiResponse<Void> updateType(@PathParam("typeId") String typeId,
                                      @Body DictTypeSaveRequest request) {
    dictService.updateType(Long.parseLong(typeId), request);
    return ApiResponse.ok();
  }

  public ApiResponse<Void> deleteType(@PathParam("typeId") String typeId) {
    dictService.deleteType(Long.parseLong(typeId));
    return ApiResponse.ok();
  }

  public ApiResponse<List<DictDataView>> listData(@PathParam("dictType") String dictType) {
    return ApiResponse.ok(dictService.data(dictType));
  }

  public ApiResponse<Long> createData(@Body DictDataSaveRequest request) {
    return ApiResponse.ok(dictService.createData(request));
  }

  public ApiResponse<Void> updateData(@PathParam("dataId") String dataId,
                                      @Body DictDataSaveRequest request) {
    dictService.updateData(Long.parseLong(dataId), request);
    return ApiResponse.ok();
  }

  public ApiResponse<Void> deleteData(@PathParam("dataId") String dataId) {
    dictService.deleteData(Long.parseLong(dataId));
    return ApiResponse.ok();
  }

  public ApiResponse<List<DictItemView>> values(@PathParam("dictType") String dictType) {
    return ApiResponse.ok(dictService.items(dictType));
  }
}
