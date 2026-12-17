package com.skillproof.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ProductionConfigValidatorTest {

    @Test
    void devMockIsAllowed() {
        assertDoesNotThrow(() -> ProductionConfigValidator.validate(
                "dev", "mock", ProductionConfigValidator.DEFAULT_JWT_SECRET));
    }

    @Test
    void prodMockIsRejected() {
        assertThrows(IllegalStateException.class, () -> ProductionConfigValidator.validate(
                "prod", "mock", "a-strong-production-secret-value-123456"));
    }

    @Test
    void prodDefaultJwtSecretIsRejected() {
        assertThrows(IllegalStateException.class, () -> ProductionConfigValidator.validate(
                "prod", "runner", ProductionConfigValidator.DEFAULT_JWT_SECRET));
        assertThrows(IllegalStateException.class, () -> ProductionConfigValidator.validate(
                "prod", "runner", ""));
    }

    @Test
    void prodRunnerWithCustomSecretIsAllowed() {
        assertDoesNotThrow(() -> ProductionConfigValidator.validate(
                "prod", "runner", "a-strong-production-secret-value-123456"));
    }

    @Test
    void blankEnvFailsClosedAsProd() {
        // 未显式设置 APP_ENV（null/空白）时按 prod fail-closed：mock 必须被拒绝。
        assertThrows(IllegalStateException.class, () -> ProductionConfigValidator.validate(
                null, "mock", "a-strong-production-secret-value-123456"));
        assertThrows(IllegalStateException.class, () -> ProductionConfigValidator.validate(
                "   ", "mock", "a-strong-production-secret-value-123456"));
        // 空 APP_ENV + runner + 强密钥：进入 prod 校验后应通过。
        assertDoesNotThrow(() -> ProductionConfigValidator.validate(
                "", "runner", "a-strong-production-secret-value-123456"));
    }

    @Test
    void prodShortJwtSecretIsRejected() {
        // 明显过短
        assertThrows(IllegalStateException.class, () -> ProductionConfigValidator.validate(
                "prod", "runner", "short-secret"));
        // 31 个字符（差 1 个）
        String len31 = "1234567890123456789012345678901";
        assertThrows(IllegalStateException.class, () -> ProductionConfigValidator.validate(
                "prod", "runner", len31));
        // 32 个字符（最小边界）应通过
        String len32 = "12345678901234567890123456789012";
        assertDoesNotThrow(() -> ProductionConfigValidator.validate(
                "prod", "runner", len32));
    }

    @Test
    void unknownEnvIsRejected() {
        // 白名单外取值（production/prd/大小写变体/拼写错误）必须拒绝启动，并在异常消息中回显原始值。
        String strongSecret = "a-strong-production-secret-value-123456";
        String[] invalidEnvs = {"production", "prd", "PRODUCTION", "random-env", "tst"};
        for (String invalid : invalidEnvs) {
            final String invalidEnv = invalid;
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> ProductionConfigValidator.validate(invalidEnv, "runner", strongSecret));
            assertTrue(ex.getMessage().contains("不支持的 APP_ENV=" + invalidEnv),
                    "异常消息应包含不支持的 APP_ENV=" + invalidEnv + "，实际：" + ex.getMessage());
        }
    }
}