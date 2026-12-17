package com.skillproof.config;

import java.io.IOException;
import java.util.UUID;

import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.skillproof.logging.LogSanitizer;
import com.skillproof.logging.RequestContext;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 为每个请求生成/透传 traceId 与 requestId，写入请求上下文与 MDC，供结构化日志与审计使用。
 * 不读取任何请求体，避免敏感数据进入日志；客户端 IP 在写入日志前脱敏。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestTraceFilter extends OncePerRequestFilter {

    private final LogSanitizer sanitizer;

    public RequestTraceFilter(LogSanitizer sanitizer) {
        this.sanitizer = sanitizer;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String traceId = nonBlank(request.getHeader("X-Trace-Id"),
                UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        String requestId = nonBlank(request.getHeader("X-Request-Id"),
                "req-" + System.currentTimeMillis());
        String clientIp = resolveClientIp(request);

        RequestContext.set(new RequestContext.Ctx(
                traceId, requestId, request.getMethod(), request.getRequestURI(), clientIp, null, null));

        MDC.put("traceId", traceId);
        MDC.put("requestId", requestId);
        MDC.put("method", request.getMethod());
        MDC.put("path", request.getRequestURI());
        MDC.put("clientIp", sanitizer.maskIp(clientIp));
        response.setHeader("X-Trace-Id", traceId);

        try {
            filterChain.doFilter(request, response);
        } finally {
            RequestContext.clear();
            MDC.clear();
        }
    }

    private String resolveClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return request.getRemoteAddr();
    }

    private String nonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}