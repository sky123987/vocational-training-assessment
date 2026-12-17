package com.skillproof.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import com.skillproof.logging.RequestContext;
import com.skillproof.service.AuditService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class RestAccessDeniedHandler implements AccessDeniedHandler {

    private final AuditService auditService;

    public RestAccessDeniedHandler(AuditService auditService) {
        this.auditService = auditService;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        auditService.record("ACCESS_DENIED", "ACCESS", "api", request.getRequestURI(),
                "DENIED", "access denied",
                Map.of("method", request.getMethod(), "path", request.getRequestURI()));

        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String traceId = RequestContext.traceId();
        response.getWriter().write("{\"status\":403,\"error\":\"Forbidden\","
                + "\"message\":\"没有权限执行该操作\",\"traceId\":\""
                + (traceId == null ? "" : traceId) + "\"}");
    }
}