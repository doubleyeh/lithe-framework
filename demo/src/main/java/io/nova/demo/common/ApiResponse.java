package io.nova.demo.common;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 统一响应体 {code, message, data}，与 mini-mall 完全一致。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(int code, String message, T data) {

  public static <T> ApiResponse<T> ok(T data) {
    return new ApiResponse<>(ErrorCode.OK.code(), ErrorCode.OK.message(), data);
  }

  public static ApiResponse<Void> ok() {
    return new ApiResponse<>(ErrorCode.OK.code(), ErrorCode.OK.message(), null);
  }

  public static <T> ApiResponse<T> fail(ErrorCode errorCode) {
    return fail(errorCode, errorCode.message());
  }

  public static <T> ApiResponse<T> fail(ErrorCode errorCode, String message) {
    return new ApiResponse<>(errorCode.code(), message, null);
  }
}
