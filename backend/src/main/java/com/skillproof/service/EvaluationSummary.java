package com.skillproof.service;

import java.util.List;

/**
 * 评测结果汇总口径：区分“自动评分项”和“待人工评分项”，并给出是否存在可用自动分。
 * 当全部观测点均为待人工评分时，scoreAvailable=false，提交总分不应落库为 0 用于展示。
 */
public final class EvaluationSummary {

    private EvaluationSummary() {
    }

    public record Summary(int autoScoredCount, int manualRequiredCount, boolean scoreAvailable) {
    }

    public static Summary from(List<ItemResult> results) {
        int auto = 0;
        int manual = 0;
        if (results != null) {
            for (ItemResult r : results) {
                if ("AUTO_EVALUATED".equals(r.evaluationStatus())) {
                    auto++;
                } else if ("MANUAL_REQUIRED".equals(r.evaluationStatus())) {
                    manual++;
                }
            }
        }
        return new Summary(auto, manual, auto > 0);
    }
}