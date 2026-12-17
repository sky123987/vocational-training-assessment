package com.skillproof.service.rubric;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 评分规则目录：集中管理三套内置 rubric，评分规则不散落在 Controller。
 */
@Component
public class RubricCatalog {

    public static final String WEB_101 = "WEB-101";
    public static final String JAVA_201 = "JAVA-201";
    public static final String DB_301 = "DB-301";

    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final Map<String, String> templates = new LinkedHashMap<>();

    public RubricCatalog() {
        templates.put(WEB_101, WEB_101_JSON);
        templates.put(JAVA_201, JAVA_201_JSON);
        templates.put(DB_301, DB_301_JSON);
    }

    public boolean hasTemplate(String code) {
        return code != null && templates.containsKey(code);
    }

    public String getTemplateJson(String code) {
        return templates.getOrDefault(code, WEB_101_JSON);
    }

    public Rubric parse(String rubricJson) {
        try {
            return objectMapper.readValue(rubricJson, Rubric.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("rubric 解析失败: " + e.getMessage());
        }
    }

    private static final String WEB_101_JSON = """
            {
              "title": "Web 前端开发实训",
              "dimensions": [
                {
                  "code": "visual", "name": "视觉还原", "weight": 30, "color": "#6366f1",
                  "items": [
                    {"code": "desktop", "name": "桌面端还原", "max": 15, "metric": "SSIM"},
                    {"code": "tablet", "name": "平板端还原", "max": 8, "metric": "SSIM"},
                    {"code": "mobile", "name": "移动端还原", "max": 7, "metric": "SSIM"}
                  ]
                },
                {
                  "code": "function", "name": "功能正确", "weight": 30, "color": "#8b5cf6",
                  "items": [
                    {"code": "search", "name": "商品搜索", "max": 10, "metric": "Playwright"},
                    {"code": "cart", "name": "加入购物车", "max": 10, "metric": "Playwright"},
                    {"code": "empty-route", "name": "空态与路由", "max": 10, "metric": "Playwright"}
                  ]
                },
                {
                  "code": "quality", "name": "代码质量", "weight": 20, "color": "#06b6d4",
                  "items": [
                    {"code": "structure", "name": "组件结构", "max": 10, "metric": "Static Analysis"},
                    {"code": "lint", "name": "Lint 检查", "max": 10, "metric": "ESLint"}
                  ]
                },
                {
                  "code": "perf", "name": "性能与可访问性", "weight": 10, "color": "#10b981",
                  "items": [
                    {"code": "lighthouse", "name": "性能评分", "max": 5, "metric": "Lighthouse"},
                    {"code": "axe", "name": "可访问性", "max": 5, "metric": "axe"}
                  ]
                },
                {
                  "code": "engineering", "name": "工程规范", "weight": 10, "color": "#f59e0b",
                  "items": [
                    {"code": "commit", "name": "提交规范", "max": 5, "metric": "Git"},
                    {"code": "readme", "name": "README 文档", "max": 5, "metric": "README"}
                  ]
                }
              ]
            }
            """;

    private static final String JAVA_201_JSON = """
            {
              "title": "Java 后端服务实训",
              "dimensions": [
                {
                  "code": "function", "name": "功能正确", "weight": 30, "color": "#6366f1",
                  "items": [
                    {"code": "borrow", "name": "借阅接口", "max": 10, "metric": "JUnit"},
                    {"code": "return-book", "name": "归还接口", "max": 10, "metric": "JUnit"},
                    {"code": "query", "name": "查询接口", "max": 10, "metric": "JUnit"}
                  ]
                },
                {
                  "code": "quality", "name": "代码质量", "weight": 20, "color": "#8b5cf6",
                  "items": [
                    {"code": "layering", "name": "分层结构", "max": 10, "metric": "Static Analysis"},
                    {"code": "static-check", "name": "静态检查", "max": 10, "metric": "SonarQube"}
                  ]
                },
                {
                  "code": "persistence", "name": "数据持久化", "weight": 20, "color": "#06b6d4",
                  "items": [
                    {"code": "entity", "name": "实体建模", "max": 10, "metric": "Review"},
                    {"code": "jpa", "name": "JPA 使用", "max": 10, "metric": "Review"}
                  ]
                },
                {
                  "code": "engineering", "name": "工程化", "weight": 15, "color": "#10b981",
                  "items": [
                    {"code": "build", "name": "构建配置", "max": 8, "metric": "Maven"},
                    {"code": "env", "name": "环境配置", "max": 7, "metric": "Review"}
                  ]
                },
                {
                  "code": "runtime", "name": "运行与可观测", "weight": 15, "color": "#f59e0b",
                  "items": [
                    {"code": "health", "name": "健康检查", "max": 8, "metric": "Actuator"},
                    {"code": "logging", "name": "日志与异常", "max": 7, "metric": "Review"}
                  ]
                }
              ]
            }
            """;

    private static final String DB_301_JSON = """
            {
              "title": "数据库设计与查询实训",
              "dimensions": [
                {
                  "code": "schema", "name": "库表设计", "weight": 30, "color": "#6366f1",
                  "items": [
                    {"code": "normalization", "name": "范式与约束", "max": 15, "metric": "Review"},
                    {"code": "index", "name": "索引设计", "max": 15, "metric": "EXPLAIN"}
                  ]
                },
                {
                  "code": "query", "name": "查询能力", "weight": 20, "color": "#8b5cf6",
                  "items": [
                    {"code": "join", "name": "多表连接", "max": 10, "metric": "SQL"},
                    {"code": "aggregate", "name": "聚合统计", "max": 10, "metric": "SQL"}
                  ]
                },
                {
                  "code": "correctness", "name": "结果正确", "weight": 30, "color": "#06b6d4",
                  "items": [
                    {"code": "result-set", "name": "结果集正确", "max": 15, "metric": "Diff"},
                    {"code": "edge-data", "name": "边界数据", "max": 15, "metric": "Diff"}
                  ]
                },
                {
                  "code": "security", "name": "安全与事务", "weight": 20, "color": "#10b981",
                  "items": [
                    {"code": "transaction", "name": "事务控制", "max": 10, "metric": "Review"},
                    {"code": "injection", "name": "注入防护", "max": 10, "metric": "Review"}
                  ]
                },
                {
                  "code": "process", "name": "过程规范", "weight": 10, "color": "#f59e0b",
                  "items": [
                    {"code": "script", "name": "脚本规范", "max": 5, "metric": "Review"},
                    {"code": "comment", "name": "注释文档", "max": 5, "metric": "Review"}
                  ]
                }
              ]
            }
            """;
}