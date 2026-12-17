package com.skillproof.service.rubric;

import java.util.Locale;
import java.util.Set;

/**
 * 评分语义策略：决定某个 rubric 观测点在「当前 Runner」下能否自动评定。
 * 原则：先看 metric 再谈 code；Manual / Review / 未知 metric 一律待人工。
 * 当前 Runner 虽能完成构建、预览、三视口截图与证据保存，但并不具备 SSIM / Playwright 交互测试 /
 * Static Analysis / ESLint / Lighthouse / axe 等的真实计算能力，因此这些指标不得伪自动评分。
 */
public final class RubricScoringPolicy {

    private RubricScoringPolicy() {
    }

    public record Decision(String status, String reason) {
    }

    /** 当前 Runner 真正能自动评定语义的 metric：本轮实现 README 规范检查。 */
    private static final Set<String> RUNNER_REAL_METRICS = Set.of("readme");

    public static Decision decideRunner(String metric, String code) {
        String m = RubricMetricCapabilities.isManual(metric) ? "manual"
                : RubricMetricCapabilities.isUnknown(metric) ? "unknown" : "known";
        if ("manual".equals(m)) {
            return manual("人工评分项（metric=" + RubricMetricCapabilities.display(metric) + "）");
        }
        if ("unknown".equals(m)) {
            return manual("未知指标（metric=" + RubricMetricCapabilities.display(metric) + "），需人工评分");
        }
        String normalized = metric == null ? "" : metric.trim().toLowerCase(Locale.ROOT);
        if (RUNNER_REAL_METRICS.contains(normalized)) {
            return new Decision("AUTO_EVALUATED", null);
        }
        return manual("当前 Runner 未真实执行该指标（metric=" + RubricMetricCapabilities.display(metric)
                + "），已保留构建产物与截图证据供人工评分");
    }

    private static Decision manual(String reason) {
        return new Decision("MANUAL_REQUIRED", reason);
    }
}