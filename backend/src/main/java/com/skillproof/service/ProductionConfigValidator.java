package com.skillproof.service;

import java.util.Locale;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

/**
 * 环境配置校验：
 * - APP_ENV 仅支持白名单 {prod, dev}；未设置/空值按 prod fail-closed 处理；
 * - APP_ENV=prod 时禁止 Mock 评测引擎（必须 ENGINE_MODE=runner）；
 * - APP_ENV=prod 时 JWT_SECRET 不能为空、不能使用内置开发默认值，且长度不少于 32 字符；
 * - 仅显式 APP_ENV=dev 允许本地 mock 演示。
 */
@Component
public class ProductionConfigValidator {

    public static final String DEFAULT_JWT_SECRET =
            "skillproof-dev-secret-key-change-in-production-0123456789abcdef";

    /** 支持的 APP_ENV 白名单；未设置/空值按 prod 语义处理，其余取值一律拒绝启动。 */
    public static final Set<String> SUPPORTED_ENVS = Set.of("prod", "dev");

    @Value("${skillproof.env:prod}")
    private String env;

    @Value("${skillproof.engine.mode:mock}")
    private String engineMode;

    @Value("${skillproof.jwt.secret:}")
    private String jwtSecret;

    @PostConstruct
    public void check() {
        validate(env, engineMode, jwtSecret);
    }

    /** 生产环境 JWT 密钥的最小长度。 */
    public static final int MIN_JWT_SECRET_LENGTH = 32;

    public static void validate(String env, String engineMode, String jwtSecret) {
        String normalizedEnv = env == null ? "" : env.trim();
        String lowerEnv = normalizedEnv.toLowerCase(Locale.ROOT);
        // 未显式设置 APP_ENV（空/null）按 prod fail-closed 处理；白名单之外的值一律拒绝启动，避免绕过生产校验。
        if (!lowerEnv.isEmpty() && !SUPPORTED_ENVS.contains(lowerEnv)) {
            throw new IllegalStateException(
                    "不支持的 APP_ENV=" + env + "，仅支持 prod/dev（未设置按 prod 处理）");
        }
        // 仅显式 APP_ENV=dev 允许本地 mock 演示。
        if ("dev".equals(lowerEnv)) {
            return;
        }
        if (!"runner".equalsIgnoreCase(engineMode == null ? "" : engineMode.trim())) {
            throw new IllegalStateException(
                    "生产环境（APP_ENV=prod）禁止使用 Mock 评测引擎，请设置 ENGINE_MODE=runner");
        }
        if (jwtSecret == null || jwtSecret.isBlank() || DEFAULT_JWT_SECRET.equals(jwtSecret)) {
            throw new IllegalStateException(
                    "生产环境（APP_ENV=prod）必须通过 JWT_SECRET 配置强随机密钥，不能使用默认开发密钥");
        }
        if (jwtSecret.trim().length() < MIN_JWT_SECRET_LENGTH) {
            throw new IllegalStateException(
                    "生产环境（APP_ENV=prod）的 JWT_SECRET 过短，至少需要 " + MIN_JWT_SECRET_LENGTH + " 个字符");
        }
    }
}