package com.skillproof.web;

import java.util.Map;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.service.SubmissionService;
import com.skillproof.web.dto.ReviewRequest;

@RestController
@RequestMapping("/api/submissions")
public class SubmissionController {

    private final SubmissionService submissionService;

    public SubmissionController(SubmissionService submissionService) {
        this.submissionService = submissionService;
    }

    @GetMapping
    public Map<String, Object> list(@AuthenticationPrincipal JwtUserPrincipal principal,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "10") int size,
                                    @RequestParam(required = false) String sort,
                                    @RequestParam(required = false) String keyword,
                                    @RequestParam(required = false) String status,
                                    @RequestParam(required = false) Long taskId,
                                    @RequestParam(required = false) String className) {
        return submissionService.list(principal, page, size, sort, keyword, status, taskId, className);
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@AuthenticationPrincipal JwtUserPrincipal principal,
                                      @PathVariable Long id) {
        return submissionService.detail(principal, id);
    }

    @PostMapping("/{id}/review")
    public Map<String, Object> review(@AuthenticationPrincipal JwtUserPrincipal principal,
                                      @PathVariable Long id,
                                      @RequestBody ReviewRequest request) {
        return submissionService.review(principal, id, request);
    }
}