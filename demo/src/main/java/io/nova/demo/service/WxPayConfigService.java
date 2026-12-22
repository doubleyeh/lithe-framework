package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.data.Transactional;
import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.common.PageResult;
import io.nova.demo.data.Entities.SysWxPayConfig;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.dto.Dtos.TenantView;
import io.nova.demo.dto.Dtos.WxPayConfigSaveRequest;
import io.nova.demo.dto.Dtos.WxPayConfigView;
import io.nova.demo.support.CurrentUser;
import io.nova.demo.support.DemoConfig;
import io.nova.demo.support.SecretCipher;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 租户微信支付配置管理（平台级，只有平台超管可用）；查询不回显任何密钥。 */
@Component
public class WxPayConfigService {

  private static final Set<String> MODES = Set.of("direct", "partner");
  private static final Set<String> LOGIN_SOURCES = Set.of("app", "sub");

  private final SqlRepo repo;
  private final SecretCipher cipher;

  public WxPayConfigService(SqlRepo repo, DemoConfig config) {
    this.repo = repo;
    this.cipher = new SecretCipher(config.secretMasterKey());
  }

  public PageResult<WxPayConfigView> page(String tenantCode, Integer status, int pageNo,
                                           int pageSize) {
    int safePageNo = Math.max(pageNo, 1);
    int safePageSize = Math.max(pageSize, 1);
    PageResult<TenantView> tenants = repo.pageTenants(tenantCode, status, safePageNo, safePageSize);
    Map<Long, SysWxPayConfig> configs = tenants.list().isEmpty() ? Map.of()
        : repo.wxPayConfigsByTenants(tenants.list().stream().map(TenantView::id).toList())
            .stream().collect(Collectors.toMap(SysWxPayConfig::tenantId, Function.identity(),
                (a, b) -> a));
    return PageResult.of(tenants.total(), tenants.list().stream()
        .map(tenant -> toView(tenant, configs.get(tenant.id())))
        .toList());
  }

  public WxPayConfigView get(long tenantId) {
    TenantView tenant = repo.pageTenants(null, null, 1, Integer.MAX_VALUE).list().isEmpty()
        ? null : null;
    // 直接查租户，保证不存在时返回 404
    var found = repo.tenantById(tenantId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "租户不存在"));
    SysWxPayConfig config = repo.wxPayConfigByTenant(tenantId).orElse(null);
    return toView(new TenantView(found.id(), found.tenantCode(), found.tenantName(),
        found.status(), found.packageId(), null, found.expireTime(), found.purgeAt(), null), config);
  }

  @Transactional
  public Long create(WxPayConfigSaveRequest request) {
    if (request.tenantId() == null) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "缺少租户");
    }
    repo.tenantById(request.tenantId())
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "租户不存在"));
    if (repo.wxPayConfigByTenant(request.tenantId()).isPresent()) {
      throw new BusinessException(ErrorCode.DATA_CONFLICT, "该租户已配置微信支付");
    }
    validate(request, true);
    String loginSource = loginSource(request);
    long id = repo.insertWxPayConfig(request.tenantId(), request.payMode(), request.mchId(),
        request.subMchId(), request.appId(), cipher.encrypt(trim(request.appSecret())),
        request.subAppId(), cipher.encrypt(trim(request.subAppSecret())), loginSource,
        cipher.encrypt(trim(request.apiV3Key())), request.merchantSerialNo(),
        cipher.encrypt(trim(request.merchantPrivateKey())), request.platformSerialNo(),
        cipher.encrypt(trim(request.platformPublicKey())),
        request.status() == null ? 1 : request.status(), request.remark());
    return id;
  }

  @Transactional
  public void update(long tenantId, WxPayConfigSaveRequest request) {
    SysWxPayConfig config = repo.wxPayConfigByTenant(tenantId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "该租户尚未配置微信支付"));
    validate(request, false);
    String loginSource = loginSource(request);
    repo.updateWxPayConfig(config.id(), request.payMode(), request.mchId(), request.subMchId(),
        request.appId(),
        keepOrReplace(request.appSecret(), config.appSecretEnc()),
        request.subAppId(),
        keepOrReplace(request.subAppSecret(), config.subAppSecretEnc()), loginSource,
        keepOrReplace(request.apiV3Key(), config.apiV3KeyEnc()), request.merchantSerialNo(),
        keepOrReplace(request.merchantPrivateKey(), config.merchantPrivateKeyEnc()),
        request.platformSerialNo(),
        keepOrReplace(request.platformPublicKey(), config.platformPublicKeyEnc()),
        request.status() == null ? 1 : request.status(), request.remark());
  }

  @Transactional
  public void updateStatus(long tenantId, int status) {
    SysWxPayConfig config = repo.wxPayConfigByTenant(tenantId)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "该租户尚未配置微信支付"));
    repo.setWxPayConfigStatus(config.id(), status);
  }

  private void validate(WxPayConfigSaveRequest request, boolean creating) {
    if (!MODES.contains(request.payMode())) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "支付模式只能是 direct 或 partner");
    }
    String loginSource = loginSource(request);
    if (!LOGIN_SOURCES.contains(loginSource)) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "登录凭据来源只能是 app 或 sub");
    }
    if ("partner".equals(request.payMode()) && isBlank(request.subMchId())) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "服务商模式必须填特约商户号");
    }
    if ("sub".equals(loginSource) && isBlank(request.subAppId())) {
      throw new BusinessException(ErrorCode.PARAM_INVALID,
          "登录用 sub 凭据时必须填特约商户小程序 appId");
    }
    if (!isBlank(request.apiV3Key()) && request.apiV3Key().trim().length() != 32) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "APIv3 密钥必须是 32 位");
    }
    if (creating) {
      requireOnCreate(request.appSecret(), "appSecret");
      requireOnCreate(request.apiV3Key(), "APIv3 密钥");
      requireOnCreate(request.merchantPrivateKey(), "商户私钥");
      if ("sub".equals(loginSource)) {
        requireOnCreate(request.subAppSecret(), "特约商户小程序 appSecret");
      }
    }
  }

  private String keepOrReplace(String incoming, String current) {
    if (isBlank(incoming)) {
      return current;
    }
    return cipher.encrypt(incoming.trim());
  }

  private static void requireOnCreate(String value, String label) {
    if (isBlank(value)) {
      throw new BusinessException(ErrorCode.PARAM_INVALID, "缺少" + label);
    }
  }

  private static String loginSource(WxPayConfigSaveRequest request) {
    return isBlank(request.loginAppSource()) ? "app" : request.loginAppSource();
  }

  private static String trim(String value) {
    return value == null ? null : value.trim();
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  private static boolean hasText(String value) {
    return value != null && !value.isEmpty();
  }

  private static WxPayConfigView toView(TenantView tenant, SysWxPayConfig config) {
    if (config == null) {
      return new WxPayConfigView(tenant.id(), tenant.tenantCode(), tenant.tenantName(),
          false, null, null, null, null, null, null, null, null,
          false, false, false, false, false, null, null, null);
    }
    return new WxPayConfigView(tenant.id(), tenant.tenantCode(), tenant.tenantName(),
        true, config.payMode(), config.mchId(), config.subMchId(), config.appId(),
        config.subAppId(), config.loginAppSource(), config.merchantSerialNo(),
        config.platformSerialNo(), hasText(config.appSecretEnc()),
        hasText(config.subAppSecretEnc()), hasText(config.apiV3KeyEnc()),
        hasText(config.merchantPrivateKeyEnc()), hasText(config.platformPublicKeyEnc()),
        config.status(), config.remark(), config.updateTime());
  }
}
