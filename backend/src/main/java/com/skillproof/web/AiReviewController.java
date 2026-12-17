package com.skillproof.web;

import java.util.Map;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.service.AiReviewService;

@RestController
@RequestMapping("/api/submissions/{id}/ai-review")
public class AiReviewController {

    private final AiReviewService aiReviewService;

    public AiReviewController(AiReviewService aiReviewService) {
        this.aiReviewService = aiReviewService;
    }

    @PostMapping
    public Map<String, Object> generate(@AuthenticationPrincipal JwtUserPrincipal principal,
                                        @PathVariable Long id) {
        return aiReviewService.generate(principal, id);
    }

    @PostMapping("/approve")
    public Map<String, Object> approve(@AuthenticationPrincipal JwtUserPrincipal principal,
                                       @PathVariable Long id) {
        return aiReviewService.approve(principal, id);
    }
}