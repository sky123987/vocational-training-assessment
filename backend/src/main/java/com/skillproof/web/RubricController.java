package com.skillproof.web;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.skillproof.service.rubric.Rubric;
import com.skillproof.service.rubric.RubricCatalog;

/**
 * 评分规则模板查询：前端自定义 rubric 编辑器用同一份后端模板，避免前后端模板漂移。
 */
@RestController
@RequestMapping("/api/rubrics")
public class RubricController {

    private final RubricCatalog rubricCatalog;

    public RubricController(RubricCatalog rubricCatalog) {
        this.rubricCatalog = rubricCatalog;
    }

    @GetMapping("/templates")
    public Map<String, Rubric> templates() {
        Map<String, Rubric> templates = new LinkedHashMap<>();
        templates.put(RubricCatalog.WEB_101, rubricCatalog.parse(rubricCatalog.getTemplateJson(RubricCatalog.WEB_101)));
        templates.put(RubricCatalog.JAVA_201, rubricCatalog.parse(rubricCatalog.getTemplateJson(RubricCatalog.JAVA_201)));
        templates.put(RubricCatalog.DB_301, rubricCatalog.parse(rubricCatalog.getTemplateJson(RubricCatalog.DB_301)));
        return templates;
    }
}
