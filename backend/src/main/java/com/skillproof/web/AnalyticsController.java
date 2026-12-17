package com.skillproof.web;

import java.util.Map;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.service.AnalyticsService;

@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/overview")
    public Map<String, Object> overview(@AuthenticationPrincipal JwtUserPrincipal principal) {
        if (!principal.isTeacher()) {
            throw ApiException.forbidden("只有教师可以查看全局统计");
        }
        return analyticsService.overview(principal);
    }

    @GetMapping("/growth")
    public Map<String, Object> growth(@AuthenticationPrincipal JwtUserPrincipal principal) {
        if (principal.getStudentId() == null) {
            throw ApiException.forbidden("当前账号未关联学生信息");
        }
        return analyticsService.growth(principal.getStudentId());
    }

    @GetMapping("/growth/{studentId}")
    public Map<String, Object> growthOf(@AuthenticationPrincipal JwtUserPrincipal principal,
                                        @PathVariable Long studentId) {
        if (!principal.isTeacher()) {
            throw ApiException.forbidden("只有教师可以查看指定学生成长");
        }
        return analyticsService.growthForTeacher(principal, studentId);
    }
}