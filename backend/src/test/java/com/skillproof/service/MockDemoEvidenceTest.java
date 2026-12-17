package com.skillproof.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MockDemoEvidenceTest {

    @Test
    void everyMetricEvidenceIsMarkedAsDemoAndHasNoRealExecutionClaim() {
        String[] metrics = {"SSIM", "Playwright", "JUnit", "SQL", "EXPLAIN", "Diff", "Lighthouse", "ESLint"};
        for (String metric : metrics) {
            String evidence = MockEvaluationEngine.demoEvidence(metric, "示例观测点");
            assertTrue(evidence.startsWith(MockEvaluationEngine.DEMO_PREFIX),
                    "Mock 证据必须以模拟演示数据开头：" + evidence);
            assertFalse(evidence.contains("通过截图比对"), evidence);
            assertFalse(evidence.contains("Playwright 用例执行"), evidence);
            assertFalse(evidence.contains("JUnit 测试套件"), evidence);
            assertFalse(evidence.contains("SQL 执行计划"), evidence);
            assertFalse(evidence.contains("结果集采样"), evidence);
        }
    }
}