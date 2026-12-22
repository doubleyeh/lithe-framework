package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.data.Transactional;
import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.common.PageResult;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.dto.Dtos.DictDataSaveRequest;
import io.nova.demo.dto.Dtos.DictDataView;
import io.nova.demo.dto.Dtos.DictItemView;
import io.nova.demo.dto.Dtos.DictTypeSaveRequest;
import io.nova.demo.dto.Dtos.DictTypeView;
import io.nova.demo.support.CurrentUser;
import java.util.List;

/** 字典类型与字典项维护（平台级）。 */
@Component
public class DictService {

  private final SqlRepo repo;
  private final AuditService audit;

  public DictService(SqlRepo repo, AuditService audit) {
    this.repo = repo;
    this.audit = audit;
  }

  public PageResult<DictTypeView> types(String dictType, String dictName,
                                        int pageNo, int pageSize) {
    if (pageNo < 1 || pageSize < 1 || pageSize > 200) {
      throw new BusinessException(ErrorCode.PARAM_INVALID);
    }
    return repo.pageDictTypes(dictType, dictName, pageNo, pageSize);
  }

  public List<DictDataView> data(String dictType) {
    return repo.dictData(dictType);
  }

  public List<DictItemView> items(String dictType) {
    return repo.dictItems(dictType);
  }

  @Transactional
  public long createType(DictTypeSaveRequest request) {
    requirePlatform();
    validateType(request);
    long id = repo.insertDictType(request.dictType(), request.dictName());
    audit.record("字典管理", "system:dict:create", "POST /system/dicts/types",
        request.dictType(), 1, null, CurrentUser.username());
    return id;
  }

  @Transactional
  public void updateType(long typeId, DictTypeSaveRequest request) {
    requirePlatform();
    validateType(request);
    repo.updateDictType(typeId, request.dictName());
    audit.record("字典管理", "system:dict:update", "PUT /system/dicts/types/" + typeId,
        request.dictType(), 1, null, CurrentUser.username());
  }

  @Transactional
  public void deleteType(long typeId) {
    requirePlatform();
    repo.deleteDictType(typeId);
    audit.record("字典管理", "system:dict:delete", "DELETE /system/dicts/types/" + typeId,
        null, 1, null, CurrentUser.username());
  }

  @Transactional
  public long createData(DictDataSaveRequest request) {
    requirePlatform();
    validateData(request);
    long id = repo.insertDictData(request.dictType(), request.dictLabel(), request.dictValue(),
        request.sortOrder() == null ? 0 : request.sortOrder());
    audit.record("字典管理", "system:dict:create", "POST /system/dicts/data",
        request.dictValue(), 1, null, CurrentUser.username());
    return id;
  }

  @Transactional
  public void updateData(long dataId, DictDataSaveRequest request) {
    requirePlatform();
    validateData(request);
    repo.updateDictData(dataId, request.dictLabel(), request.dictValue(),
        request.sortOrder() == null ? 0 : request.sortOrder());
    audit.record("字典管理", "system:dict:update", "PUT /system/dicts/data/" + dataId,
        request.dictValue(), 1, null, CurrentUser.username());
  }

  @Transactional
  public void deleteData(long dataId) {
    requirePlatform();
    repo.deleteDictData(dataId);
    audit.record("字典管理", "system:dict:delete", "DELETE /system/dicts/data/" + dataId,
        null, 1, null, CurrentUser.username());
  }

  private void requirePlatform() {
    if (!CurrentUser.superUser()) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
  }

  private static void validateType(DictTypeSaveRequest request) {
    if (request == null || request.dictType() == null || request.dictType().isBlank()
        || request.dictName() == null || request.dictName().isBlank()) {
      throw new BusinessException(ErrorCode.PARAM_INVALID);
    }
  }

  private static void validateData(DictDataSaveRequest request) {
    if (request == null || request.dictType() == null || request.dictType().isBlank()
        || request.dictLabel() == null || request.dictValue() == null) {
      throw new BusinessException(ErrorCode.PARAM_INVALID);
    }
  }
}
