package com.skillproof.logging;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import com.skillproof.security.JwtUserPrincipal;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 结构化事件日志：以 MDC 承载字段，由 JsonLogEncoder 输出单行 JSON。
 * 事件名使用枚举常量，禁止自由文本；detail 会先脱敏，且不记录请求/响应体。
 */
@Component
public class StructuredLogger {

    private static final Logger EVENT = LoggerFactory.getLogger("skillproof.event");
    private final ObjectMapper mapper = JsonMapper.builder().build();
    private final LogSanitizer sanitizer;

    @Value("${spring.application.name:skillproof}")
    private String service;

    @Value("${skillproof.env:prod}")
    private String env;

    public StructuredLogger(LogSanitizer sanitizer) {
        this.sanitizer = sanitizer;
    }

    public void event(String level, String event, String action, String resourceType, Object resourceId,
                      String message, Map<String, Object> detail) {
        doLog(level, event, action, resourceType, resourceId, message, detail, null);
    }

    public void error(String event, String action, String resourceType, Object resourceId,
                      String message, Map<String, Object> detail, Throwable throwable) {
        doLog("ERROR", event, action, resourceType, resourceId, message, detail, throwable);
    }

    private void doLog(String level, String event, String action, String resourceType, Object resourceId,
                       String message, Map<String, Object> detail, Throwable throwable) {
        setIfAbsent("service", service);
        setIfAbsent("env", env);
        RequestContext.Ctx ctx = RequestContext.current();
        JwtUserPrincipal principal = currentPrincipal();
        if (ctx != null) {
            setIfAbsent("traceId", ctx.traceId());
            setIfAbsent("requestId", ctx.requestId());
            setIfAbsent("method", ctx.method());
            setIfAbsent("path", ctx.path());
            setIfAbsent("clientIp", sanitizer.maskIp(ctx.clientIp()));
            setIfAbsent("userId", ctx.userId());
            setIfAbsent("role", ctx.role());
        }
        if (MDC.get("userId") == null && principal != null) {
            setIfAbsent("userId", String.valueOf(principal.getUserId()));
            setIfAbsent("role", principal.getRole().name());
        }
        if (event != null) MDC.put("event", event);
        if (action != null) MDC.put("action", action);
        if (resourceType != null) MDC.put("resource", resourceType);
        if (resourceId != null) MDC.put("resourceId", String.valueOf(resourceId));
        Map<String, Object> sanitized = sanitizer.sanitizeDetail(detail);
        if (sanitized != null && !sanitized.isEmpty()) {
            try {
                MDC.put("detail", mapper.writeValueAsString(sanitized));
            } catch (Exception ignore) {
                // 忽略 detail 序列化失败，绝不回退输出原始内容
            }
        }
        String safeMessage = sanitizer.sanitizeText(message == null ? "" : message);
        String lvl = level == null ? "INFO" : level.toUpperCase();
        try {
            switch (lvl) {
                case "WARN" -> EVENT.warn(safeMessage);
                case "ERROR" -> EVENT.error(safeMessage, throwable);
                default -> EVENT.info(safeMessage);
            }
        } finally {
            MDC.remove("event");
            MDC.remove("action");
            MDC.remove("resource");
            MDC.remove("resourceId");
            MDC.remove("detail");
        }
    }

    private JwtUserPrincipal currentPrincipal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof JwtUserPrincipal p) {
            return p;
        }
        return null;
    }

    private void setIfAbsent(String key, String value) {
        if (value != null && MDC.get(key) == null) {
            MDC.put(key, value);
        }
    }
}