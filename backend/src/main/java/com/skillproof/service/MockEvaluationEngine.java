package com.skillproof.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.skillproof.logging.StructuredLogger;
import com.skillproof.service.rubric.Rubric;
import com.skillproof.service.rubric.RubricCatalog;
import com.skillproof.service.rubric.RubricDimension;
import com.skillproof.service.rubric.RubricItem;
import com.skillproof.service.rubric.RubricMetricCapabilities;

/**
 * Mock 评测引擎：仅用于本地演示，按 rubric 生成确定性示例分数。
 * 所有证据均以 [模拟演示数据] 开头，summary 明确标注“Mock 模拟评测，非真实检测”；
 * 不得把模拟结果描述成真实 SSIM / Playwright / JUnit / SQL 检测结果。
 */
@Service
@ConditionalOnProperty(name = "skillproof.engine.mode", havingValue = "mock", matchIfMissing = true)
public class MockEvaluationEngine implements EvaluationEngine {

    public static final String DEMO_PREFIX = "[模拟演示数据]";

    private final EvaluationPersistenceService persistence;
    private final RubricCatalog rubricCatalog;
    private final StructuredLogger structuredLogger;

    public MockEvaluationEngine(EvaluationPersistenceService persistence, RubricCatalog rubricCatalog,
                                StructuredLogger structuredLogger) {
        this.persistence = persistence;
        this.rubricCatalog = rubricCatalog;
        this.structuredLogger = structuredLogger;
    }

    @Override
    @Async("evaluationExecutor")
    public void evaluateAsync(Long submissionId) {
        long start = System.currentTimeMillis();
        try {
            persistence.markRunning(submissionId);
            structuredLogger.event("INFO", "EVALUATION_STARTED", "EVALUATE", "submission", submissionId,
                    "mock evaluation started", Map.of("submissionId", submissionId));

            long sleepMs = 1500 + Math.floorMod(submissionId * 137L, 1000);
            Thread.sleep(sleepMs);

            EvaluationPersistenceService.EvalContext ctx = persistence.loadContext(submissionId);
            Rubric rubric = rubricCatalog.parse(ctx.rubricJson());

            List<ItemResult> results = new ArrayList<>();
            int order = 0;
            int manualCount = 0;
            double total = 0.0;
            String lowestDimension = null;
            double lowestRatio = 1.0;

            for (RubricDimension dim : rubric.dimensions()) {
                double dimScore = 0.0;
                double dimMax = 0.0;
                for (RubricItem item : dim.items()) {
                    dimMax += item.max();
                    if (RubricMetricCapabilities.isManual(item.metric())
                            || RubricMetricCapabilities.isUnknown(item.metric())) {
                        String reason = manualReason(item.metric());
                        results.add(new ItemResult(
                                dim.code(), dim.name(),
                                item.code(), item.name(),
                                dim.weight(),
                                0.0, round1(item.max()),
                                DEMO_PREFIX + " 待人工评分：" + reason,
                                "模拟演示：该项当前无法自动评估，需教师人工评分。",
                                "MANUAL", null, order++,
                                "MANUAL_REQUIRED", reason));
                        manualCount++;
                        continue;
                    }
                    double ratio = deterministicRatio(submissionId, item.code());
                    double score = round1(item.max() * ratio);
                    double confidence = round2(0.86 + deterministicConfidence(submissionId, item.code()) * 0.09);
                    String evidence = demoEvidence(item.metric(), item.name());
                    String comment = "模拟演示：" + buildComment(dim, item, ratio);

                    results.add(new ItemResult(
                            dim.code(), dim.name(),
                            item.code(), item.name(),
                            dim.weight(),
                            score, round1(item.max()),
                            evidence, comment,
                            "MOCK", confidence, order++,
                            "AUTO_EVALUATED", null));
                    total += score;
                    dimScore += score;
                }
                if (dimMax > 0) {
                    double dimRatio = dimScore / dimMax;
                    if (dimRatio < lowestRatio) {
                        lowestRatio = dimRatio;
                        lowestDimension = dim.name();
                    }
                }
            }

            double totalScore = round1(total);
            long durationMs = System.currentTimeMillis() - start;
            EvaluationSummary.Summary summaryCounts = EvaluationSummary.from(results);
            String summary;
            if (summaryCounts.autoScoredCount() == 0) {
                summary = String.format("Mock 模拟评测，非真实检测：0 项自动评分，%d 项待人工评分，暂无演示总分。",
                        summaryCounts.manualRequiredCount());
            } else {
                summary = buildSummary(ctx, rubric, totalScore, lowestDimension, lowestRatio);
                if (summaryCounts.manualRequiredCount() > 0) {
                    summary = summary + String.format("（另有 %d 项待人工评分，未计入演示总分。）",
                            summaryCounts.manualRequiredCount());
                }
            }
            persistence.complete(submissionId, results, totalScore, durationMs, summary);

            structuredLogger.event("INFO", "EVALUATION_COMPLETED", "EVALUATE", "submission", submissionId,
                    "mock evaluation completed", Map.of(
                            "submissionId", submissionId,
                            "score", totalScore,
                            "durationMs", durationMs,
                            "itemCount", results.size(),
                            "manualCount", manualCount));
        } catch (Exception e) {
            try {
                persistence.markFailed(submissionId, "评测引擎异常");
            } catch (Exception ignore) {
                // ignore
            }
            structuredLogger.error("EVALUATION_FAILED", "EVALUATE", "submission", submissionId,
                    "evaluation failed", Map.of(
                            "submissionId", submissionId,
                            "exceptionClass", e.getClass().getName()), e);
        }
    }

    private String manualReason(String metric) {
        if (RubricMetricCapabilities.isManual(metric)) {
            return "人工评分项（metric=" + RubricMetricCapabilities.display(metric) + "）";
        }
        return "未知指标（metric=" + RubricMetricCapabilities.display(metric) + "），需人工评分";
    }

    private double deterministicRatio(Long submissionId, String itemCode) {
        Random random = new Random(submissionId * 1_000_003L + itemCode.hashCode());
        return 0.72 + random.nextDouble() * 0.21;
    }

    private double deterministicConfidence(Long submissionId, String itemCode) {
        Random random = new Random(submissionId * 31L + itemCode.hashCode() * 17L + 7);
        return random.nextDouble();
    }

    /** Mock 证据统一模板：不允许出现任何“真实执行 SSIM/Playwright/JUnit/SQL”等表述。 */
    static String demoEvidence(String metric, String itemName) {
        String label = metric == null || metric.isBlank() ? "未标注指标" : metric.trim();
        return DEMO_PREFIX + " 模拟演示：该项为示例分数，未执行真实检测（metric=" + label + "，观测点=" + itemName + "）。";
    }

    private String buildComment(RubricDimension dim, RubricItem item, double ratio) {
        if (ratio >= 0.88) {
            return String.format("「%s」为示例数据，仅用于演示界面与流程。", item.name());
        }
        if (ratio >= 0.80) {
            return String.format("「%s」为示例数据，不代表真实检测结论。", item.name());
        }
        return String.format("「%s」为示例数据，请以教师复核为准。", item.name());
    }

    private String buildSummary(EvaluationPersistenceService.EvalContext ctx, Rubric rubric,
                                double totalScore, String lowestDimension, double lowestRatio) {
        String level = totalScore >= 85 ? "优秀" : totalScore >= 75 ? "良好" : totalScore >= 60 ? "合格" : "待加强";
        String focus = lowestDimension == null ? "各维度表现均衡"
                : String.format("相对薄弱的维度为「%s」（达成率 %.0f%%）", lowestDimension, lowestRatio * 100);
        return String.format("Mock 模拟评测，非真实检测：基于《%s》生成演示分数 %.1f / 100（示例数据，不代表真实检测结果），整体演示评价为「%s」。%s。该分数仅用于演示，最终成绩以教师复核为准。",
                rubric.title(), totalScore, level, focus);
    }

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}