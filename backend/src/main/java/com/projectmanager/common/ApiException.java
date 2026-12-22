package com.projectmanager.common;

public class ApiException extends RuntimeException {
  public final int status;
  public final String code;
  public final String field;

  public ApiException(int status, String code, String message) {
    this(status, code, message, null);
  }

  public ApiException(int status, String code, String message, String field) {
    super(message);
    this.status = status;
    this.code = code;
    this.field = field;
  }

  public static ApiException missing() {
    return new ApiException(404, "NOT_FOUND", "资源不存在或不可访问");
  }

  public static ApiException forbidden() {
    return new ApiException(403, "FORBIDDEN", "当前角色无权执行此操作");
  }

  public static ApiException conflict(String message) {
    return new ApiException(409, "STATE_CONFLICT", message);
  }

  public static ApiException invalid(String field, String message) {
    return new ApiException(422, "VALIDATION_ERROR", message, field);
  }
}
