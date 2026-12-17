package com.skillproof.service;

/**
 * 单个评分项的计算结果，供评测引擎产出、由持久化服务落库。
 * evaluationStatus：AUTO_EVALUATED（引擎已自动评估）/ MANUAL_REQUIRED（待人工评分）。
 * evaluationReason：标记为待人工评分时的原因（便于前端展示来源与原因）。
 */
public record ItemResult(
        String dimensionCode,
        String dimensionName,
        String itemCode,
        String itemName,
        Integer weight,
        Double score,
        Double maxScore,
        String evidence,
        String comment,
        String source,
        Double confidence,
        Integer sortOrder,
        String evaluationStatus,
        String evaluationReason
) {
}