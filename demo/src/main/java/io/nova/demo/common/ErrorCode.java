package io.nova.demo.common;

/** 与 mini-mall 保持一致的错误码，保证前端无需改动即可切换。 */
public enum ErrorCode {

  OK(0, "ok"),

  LOGIN_FAILED(40001, "用户名或密码错误"),
  ACCOUNT_LOCKED(40002, "账号已锁定,请稍后重试"),
  PARAM_INVALID(40003, "参数校验失败"),
  CAPTCHA_REQUIRED(40004, "请先完成验证码"),
  CAPTCHA_INVALID(40005, "验证码不正确或已失效"),

  UNAUTHORIZED(40100, "未登录或登录已过期"),
  TENANT_ABNORMAL(40101, "租户状态异常,请联系管理员"),
  DUPLICATE_REQUEST(40901, "请求正在处理中,请勿重复提交"),
  IP_RATE_LIMITED(42900, "请求过于频繁,请稍后重试"),

  FORBIDDEN(40300, "无操作权限"),
  PASSWORD_CHANGE_REQUIRED(40301, "请先修改初始密码"),
  MENU_OUT_OF_PACKAGE(40302, "存在不在当前套餐范围内的菜单,授权已拒绝"),

  NOT_FOUND(40400, "资源不存在"),

  BUSINESS_ERROR(50000, "业务处理失败"),
  SYSTEM_ERROR(50001, "系统异常,请稍后重试"),
  DATA_CONFLICT(50002, "数据已存在或存在引用关系");

  private final int code;
  private final String message;

  ErrorCode(int code, String message) {
    this.code = code;
    this.message = message;
  }

  public int code() {
    return code;
  }

  public String message() {
    return message;
  }
}
