package com.skillproof.service;

/**
 * 评测引擎抽象。当前为 Mock 实现，未来可替换为真实 Runner（Playwright / CCE 沙箱 / ModelArts）。
 */
public interface EvaluationEngine {

    /**
     * 异步评测一个提交。
     */
    void evaluateAsync(Long submissionId);
}