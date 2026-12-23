package io.lithe.common;

/** Stable error codes used by LITHE default HTTP error responses. */
public enum LitheErrorCode {
  BAD_REQUEST,
  NOT_FOUND,
  METHOD_NOT_ALLOWED,
  PAYLOAD_TOO_LARGE,
  TOO_MANY_REQUESTS,
  REQUEST_TIMEOUT,
  INTERNAL_ERROR;

  /**
   * Returns the stable error code string.
   *
   * @return canonical code name
   */
  public String code() {
    return name();
  }
}
