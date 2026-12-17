package com.skillproof.service.rubric;

import java.util.Locale;
import java.util.Set;

/**
 * rubric 观测点 metric 的能力分类。
 * 区分「理论上可自动评估的指标」与「需要人工判断的指标（Manual/Review）」以及未知指标，
 * 供评测引擎决定某个观测点能否自动评分、还是应标记为「待人工评分」。
 *
 * 注意：isKnownAuto 仅表示该 metric 属于可自动化类别，不代表当前引擎已经实现它；
 * 具体是否真正执行由各评测引擎（Runner/Mock）自行决定。
 */
public final class RubricMetricCapabilities {

    private RubricMetricCapabilities() {
    }

    /** 理论上可通过自动化手段评估的 metric。 */
    private static final Set<String> AUTO_METRICS = Set.of(
            "ssim", "playwright", "static analysis", "eslint", "lighthouse", "axe", "git",
            "junit", "sonarqube", "maven", "actuator", "explain", "sql", "diff", "readme");

    /** 需要人工评判的 metric。 */
    private static final Set<String> MANUAL_METRICS = Set.of("manual", "review");

    public static String normalize(String metric) {
        return metric == null ? "" : metric.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean isManual(String metric) {
        return MANUAL_METRICS.contains(normalize(metric));
    }

    public static boolean isKnownAuto(String metric) {
        return AUTO_METRICS.contains(normalize(metric));
    }

    /** 既不是已知可自动化指标，也不是人工指标（含空值）即视为未知。 */
    public static boolean isUnknown(String metric) {
        String n = normalize(metric);
        return !AUTO_METRICS.contains(n) && !MANUAL_METRICS.contains(n);
    }

    /** 用于展示的中文指标名。 */
    public static String display(String metric) {
        String n = normalize(metric);
        return n.isEmpty() ? "未标注指标" : metric.trim();
    }
}