package com.skillproof.service;

import java.time.Instant;
import java.util.Map;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.skillproof.domain.AuditLog;
import com.skillproof.logging.LogSanitizer;
import com.skillproof.logging.RequestContext;
import com.skillproof.logging.StructuredLogger;
import com.skillproof.repo.AuditLogRepository;
import com.skillproof.security.JwtUserPrincipal;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 审计服务：写入 audit_log，同时发出结构化事件日志。detail 一律脱敏，禁止记录请求/响应体与敏感字段。
 */
@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;
    private final LogSanitizer sanitizer;
    private final StructuredLogger structuredLogger;
    private final ObjectMapper mapper = JsonMapper.builder().build();

    public AuditService(AuditLogRepository auditLogRepository,
                        LogSanitizer sanitizer,
                        StructuredLogger structuredLogger) {
        this.auditLogRepository = auditLogRepository;
        this.sanitizer = sanitizer;
        this.structuredLogger = structuredLogger;
    }

    @Transactional
    public void record(String event, String action, String resourceType, Object resourceId,
                       String result, String message, Map<String, Object> detail) {
        Map<String, Object> sanitized = sanitizer.sanitizeDetail(detail);
        RequestContext.Ctx ctx = RequestContext.current();
        JwtUserPrincipal principal = currentPrincipal();

        Long actorUserId = principal != null ? principal.getUserId() : null;
        String actorRole = principal != null ? principal.getRole().name() : null;
        if (actorUserId == null && ctx != null && ctx.userId() != null) {
            try {
                actorUserId = Long.valueOf(ctx.userId());
            } catch (NumberFormatException ignore) {
                actorUserId = null;
            }
            actorRole = ctx.role();
        }

        AuditLog log = new AuditLog();
        log.setOccurredAt(Instant.now());
        log.setActorUserId(actorUserId);
        log.setActorRole(actorRole);
        log.setAction(action);
        log.setResourceType(resourceType);
        log.setResourceId(resourceId == null ? null : String.valueOf(resourceId));
        log.setResult(result);
        log.setTraceId(ctx != null ? ctx.traceId() : null);
        log.setClientIp(ctx != null ? sanitizer.maskIp(ctx.clientIp()) : null);
        if (sanitized != null && !sanitized.isEmpty()) {
            try {
                log.setDetailJson(mapper.writeValueAsString(sanitized));
            } catch (Exception ignore) {
                log.setDetailJson(null);
            }
        }
        auditLogRepository.save(log);

        String level = "FAILURE".equalsIgnoreCase(result) || "DENIED".equalsIgnoreCase(result)
                ? "WARN" : "INFO";
        structuredLogger.event(level, event, action, resourceType, resourceId, message, sanitized);
    }

    private JwtUserPrincipal currentPrincipal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof JwtUserPrincipal p) {
            return p;
        }
        return null;
    }
}