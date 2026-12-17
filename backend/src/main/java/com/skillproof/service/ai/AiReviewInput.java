package com.skillproof.service.ai;

import java.util.List;

/**
 * AI 复盘输入：构造 Prompt 的精简上下文，包含 rubric 维度、逐项评分与真实证据摘要。
 * 注意：日志/证据摘要需在上游做长度截断，避免把超大日志整体塞进 Prompt。
 */
public record AiReviewInput(
        String taskCode,
        String taskTitle,
        String rubricTitle,
        double totalScore,
        List<ScoreItemView> items,
        List<String> evidenceFiles,
        String buildLogExcerpt,
        String testReportExcerpt) {

    public record ScoreItemView(
            String dimensionName,
            String itemName,
            String itemCode,
            String metric,
            Double score,
            Double maxScore,
            String evaluationStatus,
            String comment,
            String source) {
    }
}