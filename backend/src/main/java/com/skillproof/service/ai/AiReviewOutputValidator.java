package com.skillproof.service.ai;

import java.util.List;
import java.util.Set;

/**
 * AI 输出结构校验：
 * - summary 非空；
 * - confidence 必须是 0~1 的有限数字；
 * - strengths/weaknesses 每条必须有 ref 且 ref 必须来自真实证据或评分项 code；
 * - nextSteps 必须是字符串数组，数量与单个长度受限。
 * 校验不通过时上层必须回退模板，绝不允许把不合格输出标记为 source=MODEL。
 */
public final class AiReviewOutputValidator {

    private static final int MAX_NEXT_STEPS = 8;
    private static final int MAX_NEXT_STEP_LENGTH = 300;

    private AiReviewOutputValidator() {
    }

    public static void validate(AiReviewDraft draft, Set<String> allowedRefs) {
        if (draft == null) {
            throw new IllegalArgumentException("复盘内容为空");
        }
        if (draft.summary() == null || draft.summary().isBlank()) {
            throw new IllegalArgumentException("复盘 summary 为空");
        }
        double c = draft.confidence();
        if (!Double.isFinite(c) || c < 0.0 || c > 1.0) {
            throw new IllegalArgumentException("confidence 非法（需 0~1 的有限数字）");
        }
        validatePoints("strengths", draft.strengths(), allowedRefs);
        validatePoints("weaknesses", draft.weaknesses(), allowedRefs);
        validateNextSteps(draft.nextSteps());
    }

    private static void validatePoints(String name, List<AiReviewDraft.Point> points, Set<String> allowedRefs) {
        if (points == null) {
            return;
        }
        for (AiReviewDraft.Point p : points) {
            if (p == null || p.text() == null || p.text().isBlank()) {
                throw new IllegalArgumentException(name + " 存在空文本条目");
            }
            if (p.ref() == null || p.ref().isBlank()) {
                throw new IllegalArgumentException(name + " 存在缺少 ref 的条目");
            }
            if (allowedRefs == null || !allowedRefs.contains(p.ref())) {
                throw new IllegalArgumentException(name + " 引用了不存在的证据或评分项：" + p.ref());
            }
        }
    }

    private static void validateNextSteps(List<String> nextSteps) {
        if (nextSteps == null) {
            return;
        }
        if (nextSteps.size() > MAX_NEXT_STEPS) {
            throw new IllegalArgumentException("nextSteps 数量超过上限（" + MAX_NEXT_STEPS + "）");
        }
        for (String step : nextSteps) {
            if (step == null || step.isBlank()) {
                throw new IllegalArgumentException("nextSteps 存在空条目");
            }
            if (step.length() > MAX_NEXT_STEP_LENGTH) {
                throw new IllegalArgumentException("nextSteps 单条长度超过上限（" + MAX_NEXT_STEP_LENGTH + "）");
            }
        }
    }
}