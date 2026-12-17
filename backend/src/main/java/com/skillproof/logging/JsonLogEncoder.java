package com.skillproof.logging;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.MDC;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.encoder.EncoderBase;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 单行 JSON 日志编码器。业务事件通过 MDC 注入结构化字段，框架日志也会输出为 JSON（message 字段）。
 * 异常只输出类名与栈帧（类.方法(文件:行)），不拼接异常 message，避免 SQL/URL/Token 泄漏。
 */
public class JsonLogEncoder extends EncoderBase<ILoggingEvent> {

    private final ObjectMapper mapper = JsonMapper.builder().build();

    private static final String[] CONTEXT_KEYS = {
            "service", "env", "traceId", "requestId", "userId", "role",
            "event", "action", "resource", "resourceId",
            "method", "path", "status", "durationMs", "clientIp"
    };

    @Override
    public byte[] headerBytes() {
        return null;
    }

    @Override
    public byte[] footerBytes() {
        return null;
    }

    @Override
    public byte[] encode(ILoggingEvent event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Instant.ofEpochMilli(event.getTimeStamp()).toString());
        body.put("level", event.getLevel().toString());
        for (String key : CONTEXT_KEYS) {
            String value = MDC.get(key);
            if (value != null && !value.isBlank()) {
                body.put(key, value);
            }
        }
        body.put("logger", event.getLoggerName());
        body.put("message", event.getFormattedMessage());
        String detail = MDC.get("detail");
        if (detail != null && !detail.isBlank()) {
            try {
                body.put("detail", mapper.readValue(detail, Map.class));
            } catch (Exception e) {
                body.put("detail", "******");
            }
        }
        IThrowableProxy throwable = event.getThrowableProxy();
        if (throwable != null) {
            body.put("errorClass", throwable.getClassName());
            StackTraceElementProxy[] frames = throwable.getStackTraceElementProxyArray();
            int limit = frames == null ? 0 : Math.min(8, frames.length);
            StringBuilder stack = new StringBuilder();
            for (int i = 0; i < limit; i++) {
                stack.append(frames[i].getStackTraceElement()).append('\n');
            }
            body.put("stackTop", stack.toString().trim());
        }
        String json;
        try {
            json = mapper.writeValueAsString(body);
        } catch (Exception e) {
            json = "{\"level\":\"ERROR\",\"message\":\"log encode failed\"}";
        }
        return (json + System.lineSeparator()).getBytes(StandardCharsets.UTF_8);
    }
}