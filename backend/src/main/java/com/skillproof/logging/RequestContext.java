package com.skillproof.logging;

/**
 * 请求级上下文：traceId/requestId/方法/路径/客户端 IP/当前用户，供结构化日志与审计使用。
 */
public final class RequestContext {

    public record Ctx(String traceId, String requestId, String method, String path,
                      String clientIp, String userId, String role) {
        Ctx withPrincipal(String userId, String role) {
            return new Ctx(traceId, requestId, method, path, clientIp, userId, role);
        }
    }

    private static final ThreadLocal<Ctx> HOLDER = new ThreadLocal<>();

    private RequestContext() {
    }

    public static void set(Ctx ctx) {
        HOLDER.set(ctx);
    }

    public static Ctx current() {
        return HOLDER.get();
    }

    public static void setPrincipal(String userId, String role) {
        Ctx ctx = HOLDER.get();
        if (ctx != null) {
            HOLDER.set(ctx.withPrincipal(userId, role));
        }
    }

    public static String traceId() {
        Ctx ctx = HOLDER.get();
        return ctx == null ? null : ctx.traceId();
    }

    public static String requestId() {
        Ctx ctx = HOLDER.get();
        return ctx == null ? null : ctx.requestId();
    }

    public static void clear() {
        HOLDER.remove();
    }
}