package com.skillproof.web.dto;

import java.util.List;

public record ReviewRequest(
        List<ReviewAdjustment> adjustments,
        String comment
) {
}