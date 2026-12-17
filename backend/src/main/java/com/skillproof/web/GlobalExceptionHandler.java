package com.skillproof.web;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.skillproof.logging.RequestContext;
import com.skillproof.logging.StructuredLogger;
import com.skillproof.service.AuditService;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private final StructuredLogger structuredLogger;
    private final AuditService auditService;

    public GlobalExceptionHandler(StructuredLogger structuredLogger, AuditService auditService) {
        this.structuredLogger = structuredLogger;
        this.auditService = auditService;
    }

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, Object>> handleApi(ApiException ex) {
        if (ex.getStatus() == 403) {
            recordAccessDenied();
        }
        return build(ex.getStatus(), messageForStatus(ex.getStatus()), ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex) {
        String msg = "请求参数不合法";
        FieldError fieldError = ex.getBindingResult().getFieldError();
        if (fieldError != null && fieldError.getDefaultMessage() != null) {
            msg = fieldError.getDefaultMessage();
        }
        return build(400, "Bad Request", msg);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleDenied(AccessDeniedException ex) {
        recordAccessDenied();
        return build(403, "Forbidden", "没有权限执行该操作");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegal(IllegalArgumentException ex) {
        return build(400, "Bad Request", "请求参数不合法");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleOther(Exception ex) {
        String traceId = RequestContext.traceId();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("errorCode", "INTERNAL_ERROR");
        detail.put("exceptionClass", ex.getClass().getName());
        detail.put("traceId", traceId);
        // 仅记录异常类名与栈帧，不拼接异常 message（可能含 SQL/URL/Token）
        structuredLogger.error("SERVER_ERROR", "REQUEST", "request", null,
                "internal server error", detail, ex);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", 500);
        body.put("error", "Internal Server Error");
        body.put("message", "服务器内部错误，请稍后再试");
        body.put("traceId", traceId);
        body.put("timestamp", Instant.now().toString());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }

    private void recordAccessDenied() {
        RequestContext.Ctx ctx = RequestContext.current();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("path", ctx == null ? null : ctx.path());
        detail.put("method", ctx == null ? null : ctx.method());
        auditService.record("ACCESS_DENIED", "ACCESS", "api",
                ctx == null ? null : ctx.path(), "DENIED", "access denied", detail);
    }

    private ResponseEntity<Map<String, Object>> build(int status, String error, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status);
        body.put("error", error);
        body.put("message", message);
        body.put("traceId", RequestContext.traceId());
        body.put("timestamp", Instant.now().toString());
        return ResponseEntity.status(HttpStatus.valueOf(status)).body(body);
    }

    private String messageForStatus(int status) {
        return switch (status) {
            case 400 -> "Bad Request";
            case 401 -> "Unauthorized";
            case 403 -> "Forbidden";
            case 404 -> "Not Found";
            case 409 -> "Conflict";
            case 429 -> "Too Many Requests";
            default -> "Error";
        };
    }
}