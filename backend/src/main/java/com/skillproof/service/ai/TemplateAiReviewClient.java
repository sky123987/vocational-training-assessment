package com.skillproof.service.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Component;

import com.skillproof.service.ai.AiReviewInput.ScoreItemView;

/**
 * 本地模板 AI 复盘：不依赖任何外部服务，用于未配置模型或模型调用失败时的安全回退。
 * 明确标注 source=TEMPLATE，绝不冒充真实模型输出；Mock 模拟演示数据不参与自动评分的得失分析。
 */
@Component
public class TemplateAiReviewClient implements AiReviewClient {

    @Override
    public AiReviewDraft generate(AiReviewInput input) {
        List<ScoreItemView> items = input.items() == null ? List.of() : input.items();
        boolean hasMock = items.stream().anyMatch(i -> "MOCK".equals(i.source()));

        List<ScoreItemView> scored = items.stream()
                .filter(i -> !"MANUAL_REQUIRED".equals(i.evaluationStatus())
                        && !"MOCK".equals(i.source())
                        && i.score() != null && i.maxScore() != null && i.maxScore() > 0)
                .sorted((a, b) -> Double.compare(ratio(b), ratio(a)))
                .toList();
        List<ScoreItemView> manuals = items.stream()
                .filter(i -> "MANUAL_REQUIRED".equals(i.evaluationStatus()))
                .toList();

        List<AiReviewDraft.Point> strengths = new ArrayList<>();
        for (int i = 0; i < scored.size() && strengths.size() < 3; i++) {
            ScoreItemView it = scored.get(i);
            strengths.add(new AiReviewDraft.Point(
                    String.format("「%s」达成 %.1f/%.1f（%.0f%%），表现相对突出。",
                            safe(it.itemName()), nz(it.score()), nz(it.maxScore()), ratio(it) * 100),
                    refOf(it)));
        }

        List<AiReviewDraft.Point> weaknesses = new ArrayList<>();
        List<ScoreItemView> weak = scored.stream()
                .sorted(Comparator.comparingDouble(this::ratio))
                .toList();
        for (int i = 0; i < weak.size() && weaknesses.size() < 2; i++) {
            ScoreItemView it = weak.get(i);
            weaknesses.add(new AiReviewDraft.Point(
                    String.format("「%s」仅 %.1f/%.1f，是主要失分点。",
                            safe(it.itemName()), nz(it.score()), nz(it.maxScore())),
                    refOf(it)));
        }
        for (ScoreItemView it : manuals) {
            if (weaknesses.size() >= 4) {
                break;
            }
            weaknesses.add(new AiReviewDraft.Point(
                    String.format("「%s」（metric=%s）当前为待人工评分项，需教师依据证据人工判定。",
                            safe(it.itemName()), safe(it.metric())),
                    refOf(it)));
        }

        List<String> nextSteps = new ArrayList<>();
        if (!weak.isEmpty()) {
            nextSteps.add("优先补强「" + safe(weak.get(0).itemName()) + "」，对照 rubric 观测点逐项自查。");
        }
        for (ScoreItemView it : manuals) {
            nextSteps.add("为「" + safe(it.itemName()) + "」准备可核查证据，配合教师完成人工评分。");
        }
        if (nextSteps.isEmpty()) {
            nextSteps.add("保持当前完成度，继续补充测试与文档以巩固优势。");
        }

        if (strengths.isEmpty()) {
            List<String> files = input.evidenceFiles() == null ? List.of() : input.evidenceFiles();
            if (!files.isEmpty()) {
                strengths.add(new AiReviewDraft.Point(
                        "已采集证据文件：" + files.get(0) + " 等，供复核参考。", files.get(0)));
            } else {
                strengths.add(new AiReviewDraft.Point("本次提交暂无可自动验证的证据，建议补充。", "N/A"));
            }
        }

        String summary = String.format(
                "模板复盘（未启用真实模型）：任务《%s》，AI 初评 %.1f 分，共 %d 个观测点，其中 %d 项待人工评分。本复盘由规则模板生成，仅供复核参考，不代表真实模型输出。",
                safe(input.rubricTitle()), input.totalScore(), items.size(), manuals.size());
        if (hasMock) {
            summary = summary + "注意：本次提交包含 Mock 模拟演示数据，相关分数与结论不代表真实检测。";
        }

        return new AiReviewDraft(summary, strengths, weaknesses, nextSteps, 0.30, "TEMPLATE");
    }

    private String refOf(ScoreItemView it) {
        return it.itemCode() != null && !it.itemCode().isBlank() ? it.itemCode() : safe(it.itemName());
    }

    private double ratio(ScoreItemView it) {
        if (it.maxScore() == null || it.maxScore() <= 0) {
            return 0.0;
        }
        return (it.score() == null ? 0.0 : it.score()) / it.maxScore();
    }

    private double nz(Double v) {
        return v == null ? 0.0 : v;
    }

    private String safe(String s) {
        return s == null ? "" : s;
    }
}