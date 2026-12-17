package com.skillproof.service.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.skillproof.service.ai.AiReviewInput.ScoreItemView;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * OpenAI 兼容的 AI 复盘客户端（适用于 ModelEngine / ModelArts / 任意 OpenAI Chat Completions 兼容端点）。
 * 仅在 enabled=true 且 baseUrl / apiKey / model 均配置时才可用；未配置时不报错，交由上层回退模板。
 * 约束：不记录 API Key、Authorization 与完整 Prompt；输入已在上游截断。
 */
@Component
public class OpenAiCompatibleAiReviewClient implements AiReviewClient {

    private static final String SYSTEM_PROMPT = """
            你是职业院校实训评审的复盘助手。请仅依据给定的 rubric 观测点、逐项评分与真实证据生成可审核的复盘建议。
            严禁编造不存在的文件名、命令或测试结果；strengths/weaknesses 每一点必须通过 ref 字段引用真实的证据文件名或评分项 code。
            必须输出严格的 JSON，结构如下：
            {"summary":"总体复盘","strengths":[{"text":"...","ref":"证据文件名或itemCode"}],"weaknesses":[{"text":"...","ref":"..."}],"nextSteps":["..."],"confidence":0.0到1.0的数字}
            只输出 JSON，不要输出多余文字。不要修改分数或成绩。
            """;

    @Value("${skillproof.ai-review.enabled:false}")
    private boolean enabled;
    @Value("${skillproof.ai-review.base-url:}")
    private String baseUrl;
    @Value("${skillproof.ai-review.api-key:}")
    private String apiKey;
    @Value("${skillproof.ai-review.model:}")
    private String model;
    @Value("${skillproof.ai-review.timeout-seconds:30}")
    private int timeoutSeconds;

    private final ObjectMapper mapper = JsonMapper.builder().build();
    private volatile HttpClient httpClient;

    public boolean isConfigured() {
        return enabled && notBlank(baseUrl) && notBlank(apiKey) && notBlank(model);
    }

    public String modelName() {
        return model;
    }

    public String disabledReason() {
        if (!enabled) {
            return "未启用 AI 复盘（AI_REVIEW_ENABLED=false）";
        }
        if (!notBlank(baseUrl)) {
            return "未配置 AI_REVIEW_BASE_URL";
        }
        if (!notBlank(apiKey)) {
            return "未配置 AI_REVIEW_API_KEY";
        }
        if (!notBlank(model)) {
            return "未配置 AI_REVIEW_MODEL";
        }
        return "AI 复盘未配置";
    }

    @Override
    public AiReviewDraft generate(AiReviewInput input) {
        try {
            String url = endpoint();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", model);
            payload.put("temperature", 0.2);
            payload.put("messages", List.of(
                    Map.of("role", "system", "content", SYSTEM_PROMPT),
                    Map.of("role", "user", "content", buildPrompt(input))));
            String requestBody = mapper.writeValueAsString(payload);

            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(Math.max(5, timeoutSeconds)))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = client().send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("模型服务返回 HTTP " + response.statusCode());
            }
            String content = extractContent(response.body());
            return parseDraft(content);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("调用模型失败：" + e.getClass().getSimpleName());
        }
    }

    private String endpoint() {
        String base = baseUrl.trim();
        if (base.endsWith("/chat/completions")) {
            return base;
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/chat/completions";
    }

    private String buildPrompt(AiReviewInput in) {
        StringBuilder sb = new StringBuilder();
        sb.append("注意：source=MOCK 的条目为模拟演示数据，禁止当作真实 SSIM/Playwright/JUnit/SQL 检测结论。\n");
        sb.append("任务：").append(in.taskCode()).append(" · ").append(nvl(in.taskTitle())).append('\n');
        sb.append("rubric：").append(nvl(in.rubricTitle())).append('\n');
        sb.append(String.format("AI 初评总分：%.1f%n", in.totalScore()));
        sb.append("逐项评分：\n");
        if (in.items() != null) {
            for (ScoreItemView it : in.items()) {
                sb.append(String.format("- [%s] %s/%s metric=%s 得分=%s/%s 状态=%s source=%s 评语=%s%n",
                        nvl(it.itemCode()), nvl(it.dimensionName()), nvl(it.itemName()), nvl(it.metric()),
                        it.score() == null ? "待评分" : it.score(), it.maxScore(),
                        nvl(it.evaluationStatus()), nvl(it.source()), nvl(it.comment())));
            }
        }
        if (in.evidenceFiles() != null && !in.evidenceFiles().isEmpty()) {
            sb.append("证据文件：").append(String.join(", ", in.evidenceFiles())).append('\n');
        }
        if (notBlank(in.buildLogExcerpt())) {
            sb.append("build.log 片段：\n").append(in.buildLogExcerpt()).append('\n');
        }
        if (notBlank(in.testReportExcerpt())) {
            sb.append("测试报告片段：\n").append(in.testReportExcerpt()).append('\n');
        }
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private String extractContent(String body) {
        try {
            Map<String, Object> root = mapper.readValue(body, Map.class);
            Object choicesObj = root.get("choices");
            if (!(choicesObj instanceof List<?> choices) || choices.isEmpty()) {
                throw new IllegalStateException("模型响应缺少 choices");
            }
            Object first = choices.get(0);
            if (!(first instanceof Map<?, ?> choice)) {
                throw new IllegalStateException("模型响应格式异常");
            }
            Object messageObj = choice.get("message");
            if (!(messageObj instanceof Map<?, ?> message)) {
                throw new IllegalStateException("模型响应缺少 message");
            }
            Object content = message.get("content");
            if (content instanceof String s && notBlank(s)) {
                return s;
            }
            if (content instanceof List<?> parts) {
                StringBuilder sb = new StringBuilder();
                for (Object p : parts) {
                    if (p instanceof Map<?, ?> pm && pm.get("text") != null) {
                        sb.append(pm.get("text"));
                    }
                }
                if (sb.length() > 0) {
                    return sb.toString();
                }
            }
            throw new IllegalStateException("模型响应缺少 content");
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("解析模型响应失败");
        }
    }

    @SuppressWarnings("unchecked")
    private AiReviewDraft parseDraft(String content) {
        String json = extractJson(content);
        try {
            Map<String, Object> m = mapper.readValue(json, Map.class);
            String summary = str(m.get("summary"));
            List<AiReviewDraft.Point> strengths = parsePoints(m.get("strengths"));
            List<AiReviewDraft.Point> weaknesses = parsePoints(m.get("weaknesses"));
            List<String> nextSteps = parseStrings(m.get("nextSteps"));
            double confidence = parseConfidenceStrict(m.get("confidence"));
            return new AiReviewDraft(summary, strengths, weaknesses, nextSteps, confidence, "MODEL");
        } catch (Exception e) {
            throw new IllegalStateException("模型输出不是合法 JSON 或字段非法，已拒绝作为真实模型结果");
        }
    }

    /** confidence 严格解析：缺失、非数字、非有限数或超出 0~1 均抛异常（触发上层模板回退）。 */
    static double parseConfidenceStrict(Object value) {
        if (value == null) {
            throw new IllegalArgumentException("confidence 缺失");
        }
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException("confidence 非数字");
        }
        double v = number.doubleValue();
        if (!Double.isFinite(v) || v < 0.0 || v > 1.0) {
            throw new IllegalArgumentException("confidence 超出 0~1");
        }
        return v;
    }

    private String extractJson(String content) {
        if (content == null) {
            return "{}";
        }
        String t = content.trim();
        int start = t.indexOf('{');
        int end = t.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return t.substring(start, end + 1);
        }
        return t;
    }

    private List<AiReviewDraft.Point> parsePoints(Object obj) {
        List<AiReviewDraft.Point> points = new ArrayList<>();
        if (obj instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    points.add(new AiReviewDraft.Point(str(m.get("text")), str(m.get("ref"))));
                } else if (o != null) {
                    points.add(new AiReviewDraft.Point(String.valueOf(o), ""));
                }
            }
        }
        return points;
    }

    /** nextSteps 必须是字符串数组；非字符串元素直接拒绝。 */
    private List<String> parseStrings(Object obj) {
        List<String> list = new ArrayList<>();
        if (obj == null) {
            return list;
        }
        if (!(obj instanceof List<?> arr)) {
            throw new IllegalArgumentException("nextSteps 不是数组");
        }
        for (Object o : arr) {
            if (!(o instanceof String s)) {
                throw new IllegalArgumentException("nextSteps 含非字符串元素");
            }
            list.add(s);
        }
        return list;
    }

    private HttpClient client() {
        if (httpClient == null) {
            synchronized (this) {
                if (httpClient == null) {
                    httpClient = HttpClient.newBuilder()
                            .connectTimeout(Duration.ofSeconds(Math.max(5, timeoutSeconds)))
                            .build();
                }
            }
        }
        return httpClient;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static double parseDouble(Object o) {
        if (o instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(o));
        } catch (Exception e) {
            return 0.0;
        }
    }

    private static double clamp(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }
}