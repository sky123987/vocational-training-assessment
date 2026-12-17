package com.skillproof.web.dto;

public record ReviewAdjustment(
        Long itemId,
        Double score,
        String comment,
        String reason
) {
}