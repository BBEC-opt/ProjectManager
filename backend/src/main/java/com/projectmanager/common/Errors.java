package com.projectmanager.common;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class Errors {
  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(Errors.class);

  public record ErrorBody(
      String code, String message, Map<String, String> fieldErrors, String requestId) {}

  public static ErrorBody body(
      String code, String message, Map<String, String> fields, HttpServletRequest request) {
    Object id = request.getAttribute("requestId");
    return new ErrorBody(
        code, message, fields, id == null ? UUID.randomUUID().toString() : id.toString());
  }

  @ExceptionHandler(ApiException.class)
  ResponseEntity<ErrorBody> business(ApiException e, HttpServletRequest r) {
    return ResponseEntity.status(e.status)
        .body(
            body(
                e.code,
                e.getMessage(),
                e.field == null ? Map.of() : Map.of(e.field, e.getMessage()),
                r));
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  ResponseEntity<ErrorBody> validation(MethodArgumentNotValidException e, HttpServletRequest r) {
    Map<String, String> fields = new LinkedHashMap<>();
    e.getBindingResult()
        .getFieldErrors()
        .forEach(f -> fields.put(f.getField(), f.getDefaultMessage()));
    return ResponseEntity.unprocessableEntity()
        .body(body("VALIDATION_ERROR", "请检查输入字段", fields, r));
  }

  @ExceptionHandler({
    HttpMessageNotReadableException.class,
    MethodArgumentTypeMismatchException.class,
    IllegalArgumentException.class
  })
  ResponseEntity<ErrorBody> malformed(Exception e, HttpServletRequest r) {
    return ResponseEntity.unprocessableEntity()
        .body(body("VALIDATION_ERROR", "参数格式不正确", Map.of(), r));
  }

  @ExceptionHandler({
    ObjectOptimisticLockingFailureException.class,
    jakarta.persistence.OptimisticLockException.class
  })
  ResponseEntity<ErrorBody> version(Exception e, HttpServletRequest r) {
    return ResponseEntity.status(409).body(body("VERSION_CONFLICT", "内容已更新，请刷新并核对草稿", Map.of(), r));
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  ResponseEntity<ErrorBody> integrity(Exception e, HttpServletRequest r) {
    return ResponseEntity.status(409).body(body("STATE_CONFLICT", "记录已存在或关联状态已变化", Map.of(), r));
  }

  @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
  ResponseEntity<ErrorBody> notFound(Exception e, HttpServletRequest r) {
    return ResponseEntity.status(404).body(body("NOT_FOUND", "资源不存在", Map.of(), r));
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<ErrorBody> unexpected(Exception e, HttpServletRequest r) {
    // Avoid request bodies, SQL values and credentials in application error logs.
    log.error("Request {} failed ({})", r.getAttribute("requestId"), e.getClass().getSimpleName());
    return ResponseEntity.internalServerError()
        .body(body("INTERNAL_ERROR", "服务暂时不可用，请稍后重试", Map.of(), r));
  }
}
