package com.skillproof.web;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class HealthController {

    @Value("${spring.application.name:skillproof}")
    private String serviceName;

    @Value("${skillproof.engine.mode:mock}")
    private String engineMode;

    @Value("${skillproof.runner.enabled:true}")
    private boolean runnerEnabled;

    @Value("${skillproof.ai-review.enabled:false}")
    private boolean aiReviewEnabled;

    @GetMapping("/health")
    public Map<String, Object> health() {
        boolean runner = "runner".equalsIgnoreCase(engineMode);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("service", serviceName);
        body.put("status", "ok");
        body.put("mode", runner ? "runner-evaluation" : "mock-evaluation");
        body.put("engineMode", runner ? "runner" : "mock");
        body.put("runnerEnabled", runnerEnabled);
        // Runner 在宿主机直接执行构建脚本，不是容器沙箱。
        body.put("runnerSandbox", false);
        body.put("runnerSecurityNote", "Runner 在宿主机执行，非容器沙箱，仅适用于可信输入/本地演示");
        body.put("capabilities", (runner && runnerEnabled)
                ? List.of("构建", "预览", "三视口截图", "README 检查", "构建产物关键字检查")
                : List.of());
        Map<String, Object> evaluation = new LinkedHashMap<>();
        evaluation.put("auto", List.of("README 检查"));
        evaluation.put("manual", List.of("SSIM", "Playwright", "Static Analysis", "ESLint",
                "Lighthouse", "axe", "Git", "Manual/Review 及未实现指标"));
        evaluation.put("note", "除 README 外，其余指标在本轮仍为待人工评分，不伪造自动分");
        body.put("evaluationCapabilities", evaluation);
        Map<String, Object> integrations = new LinkedHashMap<>();
        integrations.put("aiReview", aiReviewEnabled ? "已启用配置（未对真实模型服务验证）" : "未启用（模板回退）");
        integrations.put("obs", "未接通（占位实现）");
        integrations.put("redis", "未接通");
        integrations.put("codearts", "未接通");
        body.put("integrations", integrations);
        body.put("version", "1.0.0");
        body.put("time", Instant.now().toString());
        return body;
    }
}