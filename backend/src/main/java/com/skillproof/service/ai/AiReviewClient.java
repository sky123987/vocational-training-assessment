package com.skillproof.service.ai;

/**
 * 可替换的 AI 复盘客户端。真实实现走 ModelEngine / OpenAI 兼容服务；无配置时由模板实现兜底。
 */
public interface AiReviewClient {

    AiReviewDraft generate(AiReviewInput input);
}