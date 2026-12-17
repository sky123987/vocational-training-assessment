package com.skillproof.service.ai;

import java.util.List;

/**
 * AI 复盘草稿。source：MODEL（真实模型）/ TEMPLATE（本地模板回退）。
 * strengths/weaknesses 的每一点都必须通过 ref 引用真实证据文件名或评分项 code。
 */
public record AiReviewDraft(
        String summary,
        List<Point> strengths,
        List<Point> weaknesses,
        List<String> nextSteps,
        double confidence,
        String source) {

    public record Point(String text, String ref) {
    }
}